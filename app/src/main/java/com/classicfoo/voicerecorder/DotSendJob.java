package com.classicfoo.voicerecorder;

import android.app.job.*;
import android.content.*;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Durable background queue. Newly finalised recordings are queued individually for Big Mac. */
public class DotSendJob extends JobService {
    static final int JOB=49202;
    static final Object LOCK=new Object();
    static volatile boolean active=false;
    static volatile String progress="";
    private static final AtomicBoolean polling=new AtomicBoolean(false);
    private static volatile long nextPoll=0;
    private AtomicBoolean cancelled; private Thread thread;
    static File folder(Context c){File f=new File(c.getFilesDir(),"dot-outbox");if(!f.exists())f.mkdirs();return f;}
    static final class Batch{
        String id,status="queued",error="";long created;ArrayList<String> clips=new ArrayList<>();
        JSONObject json()throws Exception{return new JSONObject().put("id",id).put("created",created).put("clips",new JSONArray(clips)).put("status",status).put("error",error);}
    }
    static File file(Context c,String id){if(!ClipStore.valid(id))throw new IllegalArgumentException();return new File(folder(c),id+".json");}
    static void save(Context c,Batch b)throws Exception{synchronized(LOCK){AtomicFile f=new AtomicFile(file(c,b.id));FileOutputStream out=f.startWrite();try{out.write(b.json().toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(out);}catch(Exception e){f.failWrite(out);throw e;}}}
    static List<Batch> list(Context c){synchronized(LOCK){ArrayList<Batch> result=new ArrayList<>();File[] files=folder(c).listFiles((d,s)->s.endsWith(".json"));if(files!=null)for(File f:files)try{JSONObject o=new JSONObject(new String(new AtomicFile(f).readFully(),StandardCharsets.UTF_8));Batch b=new Batch();b.id=o.getString("id");if(!ClipStore.valid(b.id))continue;b.created=o.getLong("created");b.status=o.optString("status","queued");b.error=o.optString("error");JSONArray ids=o.getJSONArray("clips");for(int i=0;i<ids.length();i++)if(ClipStore.valid(ids.getString(i)))b.clips.add(ids.getString(i));if(!b.clips.isEmpty())result.add(b);}catch(Exception ignored){}result.sort(Comparator.comparingLong(b->b.created));return result;}}
    static boolean configured(Context c){return TitleJob.prefs(c).getString("title_token","").trim().length()>=24;}
    static Set<String> pendingIds(Context c){Set<String> ids=new HashSet<>();for(Batch b:list(c))ids.addAll(b.clips);return ids;}
    static boolean pending(Context c,String clipId){return pendingIds(c).contains(clipId);}
    // Only new recordings explicitly made in this auto-delivery version are eligible.
    // A deterministic batch ID preserves idempotency across process death and retries.
    static void recoverNew(Context c){
        synchronized(LOCK){
            Set<String> pending=pendingIds(c);
            for(ClipStore.Clip v:ClipStore.list(c)){
                if(!AutoDelivery.shouldQueue(v.autoSend,v.target,v.dotPromptId,pending.contains(v.id)))continue;
                Batch b=new Batch();
                b.id=AutoDelivery.batchId(v.id);
                b.created=System.currentTimeMillis();b.clips.add(v.id);
                try{save(c,b);ClipStore.beginDot(c,v.id,promptId(b,v.id),b.created);}
                catch(Exception ignored){/* Audio and delivery intent remain on device. */}
            }
        }
    }
    static String promptId(Batch b,String id){return UUID.nameUUIDFromBytes((b.id+":"+id).getBytes(StandardCharsets.UTF_8)).toString();}
    // Poll only while the Recorder UI is visible; server completion time is durable.
    static void pollReceipts(Context c,List<ClipStore.Clip> clips){
        if(!configured(c)||android.os.SystemClock.elapsedRealtime()<nextPoll||!polling.compareAndSet(false,true))return;
        ArrayList<ClipStore.Clip> waiting=new ArrayList<>();
        for(ClipStore.Clip v:clips)if(ClipStore.valid(v.dotPromptId)&&("queued".equals(v.dotState)||"processing".equals(v.dotState)))waiting.add(v);
        if(waiting.isEmpty()){polling.set(false);return;}
        Context app=c.getApplicationContext();
        new Thread(()->{try{
            AtomicBoolean stop=new AtomicBoolean(false);
            for(ClipStore.Clip v:waiting){
                JSONObject receipt=api(app,"GET","/api/dot-inbox/"+v.dotPromptId,null,stop);
                if("missing".equals(receipt.optString("status")))ClipStore.dotUnknown(app,v.id,v.dotPromptId);
                else ClipStore.dotReceipt(app,v.id,v.dotPromptId,receipt);
            }
        }catch(Exception ignored){}finally{nextPoll=android.os.SystemClock.elapsedRealtime()+4000;polling.set(false);}},"dot-receipts").start();
    }
    static void schedule(Context c){
        if(!configured(c)||active)return;
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(js.getPendingJob(JOB)!=null)return;
        boolean queued=false;for(Batch b:list(c))if("queued".equals(b.status)){queued=true;break;}
        if(queued)js.schedule(new JobInfo.Builder(JOB,new ComponentName(c,DotSendJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }
    static void retry(Context c){for(Batch b:list(c))if("failed".equals(b.status))try{b.status="queued";b.error="";save(c,b);for(String id:b.clips)ClipStore.beginDot(c,id,promptId(b,id),b.created);}catch(Exception ignored){}schedule(c);}
    static void cancelFailed(Context c){synchronized(LOCK){for(Batch b:list(c))if("failed".equals(b.status))new AtomicFile(file(c,b.id)).delete();}}
    static String status(Context c){int count=0,failed=0;String error="";for(Batch b:list(c)){count+=b.clips.size();if("failed".equals(b.status)){failed++;error=b.error;}}if(count==0)return "";return !configured(c)?"Set up delivery in Settings":failed>0?error:active&&!progress.isEmpty()?progress:count+" waiting to send";}
    @Override public boolean onStartJob(JobParameters p){
        if(!configured(this))return false;
        recoverNew(this);
        cancelled=new AtomicBoolean(false);AtomicBoolean stop=cancelled;active=true;
        thread=new Thread(()->{boolean retry=false;try{
            for(Batch b:list(this)){if(stop.get())break;if(!"queued".equals(b.status))continue;
                try{deliver(b,stop);}catch(Exception e){if(stop.get())break;
                    String msg=e instanceof IOException&&e.getMessage()!=null?e.getMessage():"Couldn't send recording. Originals retained.";
                    boolean permanent=msg.contains("token")||msg.contains("4 hours")||msg.contains("no longer exists")||msg.contains("too long")||msg.contains("too large")||msg.contains("No readable speech")||msg.contains("Could not transcribe")||msg.contains("Inbox rejected");
                    b.status=permanent?"failed":"queued";b.error=msg;try{save(this,b);if(permanent)for(String id:b.clips)ClipStore.dotFailed(this,id,promptId(b,id));}catch(Exception ignored){}if(!permanent)retry=true;
                }
            }
        }finally{active=false;progress="";if(!stop.get()){if(!retry)for(Batch b:list(this))if("queued".equals(b.status)){retry=true;break;}jobFinished(p,retry);
            // Cover a new clip finalised while this job was winding down.
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->schedule(this),1000);}}},"direct-dot-inbox");thread.start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){if(cancelled!=null)cancelled.set(true);if(thread!=null)thread.interrupt();active=false;return true;}
    private static JSONObject api(Context context,String method,String path,JSONObject body,AtomicBoolean stop)throws Exception{
        if(stop.get())throw new InterruptedIOException();
        HttpURLConnection c=(HttpURLConnection)new URL(TitleJob.BASE+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestMethod(method);
        c.setRequestProperty("Authorization","Bearer "+TitleJob.prefs(context).getString("title_token","").trim());c.setRequestProperty("User-Agent","ClassicfooVoiceRecorder/1.5");c.setRequestProperty("Accept","application/json");
        try{
            if(body!=null){byte[] b=body.toString().getBytes(StandardCharsets.UTF_8);if(b.length>450000)throw new IOException("Prompt part is too long. Original retained.");c.setDoOutput(true);c.setFixedLengthStreamingMode(b.length);c.setRequestProperty("Content-Type","application/json");try(OutputStream out=c.getOutputStream()){out.write(b);}}
            int code=c.getResponseCode();if(code==404)return new JSONObject().put("status","missing");
            if(code==401||code==403)throw new IOException("Check your title-service token in Settings.");
            if(code==400)throw new IOException("Inbox rejected the prompt part. Original retained.");
            if(code<200||code>=300)throw new IOException("Big Mac inbox is temporarily unavailable.");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];for(int n;(n=in.read(b))!=-1;){out.write(b,0,n);if(out.size()>32768)throw new IOException("Invalid response");}return new JSONObject(out.toString(StandardCharsets.UTF_8.name()));}
        }finally{c.disconnect();}
    }
    private void deliver(Batch b,AtomicBoolean stop)throws Exception{
        JSONObject existing=api(this,"GET","/api/dot-inbox/"+b.id,null,stop);
        if(!"missing".equals(existing.optString("status"))&&b.id.equals(existing.optString("id"))){
            JSONArray children=existing.optJSONArray("children");
            if(children!=null&&children.length()==b.clips.size())for(int i=0;i<b.clips.size();i++){
                String id=b.clips.get(i),child=children.getString(i);
                ClipStore.beginDot(this,id,child,b.created);
                ClipStore.dotReceipt(this,id,child,api(this,"GET","/api/dot-inbox/"+child,null,stop));
            }
            complete(b);return;
        }
        TranscriptClient transcriber=new TranscriptClient(this,stop);
        for(int i=0;i<b.clips.size();i++){
            if(stop.get())throw new InterruptedIOException();
            ClipStore.Clip v=ClipStore.read(this,b.clips.get(i));if(v==null)throw new IOException("A recording no longer exists.");
            String promptId=promptId(b,v.id);
            ClipStore.beginDot(this,v.id,promptId,b.created);
            JSONObject receipt=api(this,"GET","/api/dot-inbox/"+promptId,null,stop);
            if(promptId.equals(receipt.optString("id"))&&Arrays.asList("queued","processing","complete").contains(receipt.optString("status"))){ClipStore.dotReceipt(this,v.id,promptId,receipt);continue;}
            progress="Transcribing "+(i+1)+" of "+b.clips.size()+" for Big Mac";
            String transcript=transcriber.transcript(v.id);
            // Split on code point boundaries, never through a surrogate pair.
            int chars=transcript.codePointCount(0,transcript.length());
            int count=(chars+3999)/4000;
            if(count>64)throw new IOException("Prompt is too large (over 256,000 characters). Original retained.");
            JSONObject meta=new JSONObject().put("id",v.id).put("title",v.title).put("created",v.created).put("duration",v.duration);
            int start=0;
            for(int part=0;part<count;part++){
                int end=transcript.offsetByCodePoints(start,Math.min(4000,chars-part*4000));
                progress="Sending prompt "+(i+1)+" of "+b.clips.size()+" · part "+(part+1)+"/"+count;
                JSONObject result=api(this,"POST","/api/dot-inbox/part",new JSONObject().put("id",promptId).put("recording",meta).put("index",part).put("count",count).put("text",transcript.substring(start,end)),stop);
                if(!promptId.equals(result.optString("id")))throw new IOException("Inbox receipt could not be verified.");
                String status=result.optString("status");
                if(Arrays.asList("queued","processing","complete").contains(status)){ClipStore.dotReceipt(this,v.id,promptId,result);break;}
                if(!"assembling".equals(status)||part==count-1)throw new IOException("Inbox receipt could not be verified.");
                start=end;
            }
            ClipStore.dotReceipt(this,v.id,promptId,api(this,"GET","/api/dot-inbox/"+promptId,null,stop));
        }
        complete(b);
    }
    private void complete(Batch b)throws Exception{for(String id:b.clips)ClipStore.target(this,id,"Big Mac");synchronized(LOCK){new AtomicFile(file(this,b.id)).delete();}}
}
