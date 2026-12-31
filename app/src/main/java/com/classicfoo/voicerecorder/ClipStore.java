package com.classicfoo.voicerecorder;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class ClipStore {
    static final Object LOCK=new Object();
    static final class Clip {
        String id,title,target="",titleState="pending",jobId="",transcript="",transcriptJob="";
        long created,duration,bytes;
        String dotPromptId="",dotState="";
        long dotStartedAt=0,dotElapsed=-1;
        boolean forwarded(){return !target.isEmpty()&&(!"Big Mac".equals(target)||dotState.isEmpty()||"complete".equals(dotState));}
        boolean manualTitle=false,autoSend=false;
        Clip(String id,long created,long duration,long bytes){this.id=id;this.created=created;this.duration=duration;this.bytes=bytes;this.title="Recording "+new java.text.SimpleDateFormat("d MMM HH:mm",Locale.getDefault()).format(new Date(created));}
        JSONObject json()throws Exception {return new JSONObject().put("id",id).put("title",title).put("created",created).put("duration",duration).put("bytes",bytes).put("target",target).put("titleState",titleState).put("jobId",jobId).put("manualTitle",manualTitle).put("autoSend",autoSend).put("transcript",transcript).put("transcriptJob",transcriptJob).put("dotPromptId",dotPromptId).put("dotState",dotState).put("dotStartedAt",dotStartedAt).put("dotElapsed",dotElapsed);}
    }
    static File dir(Context c){File f=new File(c.getFilesDir(),"recordings");if(!f.exists())f.mkdirs();return f;}
    static boolean valid(String id){return id!=null&&id.matches("[0-9a-f-]{36}");}
    static File audio(Context c,String id){if(!valid(id))throw new IllegalArgumentException("bad recording id");return new File(dir(c),id+".m4a");}
    static File meta(Context c,String id){if(!valid(id))throw new IllegalArgumentException("bad recording id");return new File(dir(c),id+".json");}
    static void save(Context c,Clip v)throws Exception{synchronized(LOCK){AtomicFile f=new AtomicFile(meta(c,v.id));FileOutputStream out=f.startWrite();try{out.write(v.json().toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(out);}catch(Exception e){f.failWrite(out);throw e;}}}
    static Clip read(Context c,String id){synchronized(LOCK){try{File a=audio(c,id);if(!a.isFile())return null;JSONObject o=new JSONObject(new String(new AtomicFile(meta(c,id)).readFully(),StandardCharsets.UTF_8));Clip v=new Clip(id,o.getLong("created"),o.getLong("duration"),a.length());v.title=o.getString("title");v.target=o.optString("target");v.titleState=o.optString("titleState","pending");v.jobId=o.optString("jobId");v.manualTitle=o.optBoolean("manualTitle");v.autoSend=o.optBoolean("autoSend",false);v.transcript=o.optString("transcript");v.transcriptJob=o.optString("transcriptJob");v.dotPromptId=o.optString("dotPromptId");v.dotState=o.optString("dotState");v.dotStartedAt=o.optLong("dotStartedAt",0);v.dotElapsed=o.optLong("dotElapsed",-1);return v;}catch(Exception e){return null;}}}
    static List<Clip> list(Context c){synchronized(LOCK){List<Clip> out=new ArrayList<>();File[] files=dir(c).listFiles((d,n)->n.endsWith(".m4a"));if(files!=null)for(File a:files){String id=a.getName().substring(0,a.getName().length()-4);if(!valid(id))continue;Clip v=read(c,id);if(v==null){try(MediaMetadataRetriever m=new MediaMetadataRetriever()){m.setDataSource(a.getAbsolutePath());long duration=Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));if(duration<=0)continue;v=new Clip(id,a.lastModified(),duration,a.length());save(c,v);}catch(Exception ex){continue;}}out.add(v);}out.sort((a,b)->Long.compare(b.created,a.created));return out;}}
    static boolean remove(Context c,String id){synchronized(LOCK){File a=audio(c,id);if(a.exists()&&!a.delete())return false;new AtomicFile(meta(c,id)).delete();File d=new File(c.getFilesDir(),"transcript-parts/"+id);File[] files=d.listFiles();if(files!=null)for(File f:files)f.delete();d.delete();return true;}}
    static void beginDot(Context c,String id,String promptId,long started)throws Exception{
        synchronized(LOCK){Clip v=read(c,id);if(v==null)return;
            if(!promptId.equals(v.dotPromptId)){v.dotPromptId=promptId;v.dotStartedAt=started;v.dotElapsed=-1;v.dotState="sending";}
            else if("failed".equals(v.dotState))v.dotState="sending";
            else return;
            save(c,v);
        }
    }
    static void dotFailed(Context c,String id,String promptId)throws Exception{
        synchronized(LOCK){Clip v=read(c,id);if(v!=null&&promptId.equals(v.dotPromptId)&&"sending".equals(v.dotState)){v.dotState="failed";save(c,v);}}
    }
    static void dotReceipt(Context c,String id,String promptId,JSONObject receipt)throws Exception{
        if(!promptId.equals(receipt.optString("id")))return;
        String state=receipt.optString("status");
        if(!Arrays.asList("queued","processing","complete").contains(state))return;
        if("complete".equals(state)&&!receipt.has("server_time_ms"))state="queued";
        synchronized(LOCK){Clip v=read(c,id);if(v==null||!promptId.equals(v.dotPromptId))return;
            if("complete".equals(v.dotState)&&!"complete".equals(state))return;
            if("processing".equals(v.dotState)&&"queued".equals(state))return;
            long elapsed=v.dotElapsed;
            if("complete".equals(state)&&elapsed<0){
                long completed=receipt.optLong("completed_at_ms",0),serverNow=receipt.optLong("server_time_ms",0);
                if(completed>0&&serverNow>=completed&&v.dotStartedAt>0){
                    // Server timestamp stops the clock even when the phone is offline.
                    elapsed=Math.max(0,System.currentTimeMillis()-v.dotStartedAt-(serverNow-completed));
                }
            }
            if(state.equals(v.dotState)&&elapsed==v.dotElapsed&&"Big Mac".equals(v.target))return;
            v.dotState=state;v.dotElapsed=elapsed;v.target="Big Mac";save(c,v);
        }
    }
    static void dotUnknown(Context c,String id,String promptId)throws Exception{
        synchronized(LOCK){Clip v=read(c,id);if(v!=null&&promptId.equals(v.dotPromptId)&&("queued".equals(v.dotState)||"processing".equals(v.dotState))){v.dotState="unknown";save(c,v);}}
    }
    static void target(Context c,String id,String target)throws Exception{synchronized(LOCK){Clip v=read(c,id);if(v!=null){v.target=target;if(!"Big Mac".equals(target)){v.dotPromptId="";v.dotState="";v.dotStartedAt=0;v.dotElapsed=-1;}save(c,v);}}}
    static void rename(Context c,String id,String title)throws Exception{synchronized(LOCK){Clip v=read(c,id);if(v!=null){v.title=title;v.manualTitle=true;v.titleState="done";v.jobId="";save(c,v);}}}
}
