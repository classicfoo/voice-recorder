package com.classicfoo.voicerecorder;

import android.app.job.*;
import android.content.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public class TitleJob extends JobService {
    static final int JOB=49201;
    static final String BASE="https://voice-titles.classicfoo.com";
    static volatile boolean active=false;
    private Thread thread;
    private final AtomicBoolean cancelled=new AtomicBoolean(false);
    static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("settings",Context.MODE_PRIVATE);}
    static boolean configured(Context c){return prefs(c).getBoolean("auto_titles",false)&&prefs(c).getString("title_token","").length()>=24;}
    static void schedule(Context c){
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(!configured(c)){js.cancel(JOB);return;}
        if(active||js.getPendingJob(JOB)!=null)return;
        boolean pending=false;for(ClipStore.Clip v:ClipStore.list(c))if(!v.manualTitle&&!"done".equals(v.titleState)&&!"failed".equals(v.titleState)){pending=true;break;}
        if(!pending)return;
        js.schedule(new JobInfo.Builder(JOB,new ComponentName(c,TitleJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }
    @Override public boolean onStartJob(JobParameters p){
        if(!configured(this))return false;
        cancelled.set(false);active=true;
        thread=new Thread(()->{boolean retry=false;try{
            for(ClipStore.Clip v:ClipStore.list(this)){
                if(cancelled.get()||!configured(this))break;
                if(v.manualTitle||"done".equals(v.titleState)||"failed".equals(v.titleState))continue;
                if(v.bytes>10*1024*1024L){setError(v.id,"too-large");continue;}
                try{process(v);}catch(SecurityException e){setError(v.id,"auth");break;}catch(Exception e){retry=true;setRetry(v.id);break;}
            }
        }finally{active=false;if(!cancelled.get())jobFinished(p,retry);}},"voice-title");thread.start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){cancelled.set(true);Thread t=thread;if(t!=null)t.interrupt();active=false;return configured(this);}
    void setRetry(String id){synchronized(ClipStore.LOCK){try{ClipStore.Clip v=ClipStore.read(this,id);if(v!=null&&!v.manualTitle){v.titleState="pending";ClipStore.save(this,v);}}catch(Exception ignored){}}}
    void setError(String id,String why){synchronized(ClipStore.LOCK){try{ClipStore.Clip v=ClipStore.read(this,id);if(v!=null&&!v.manualTitle){v.titleState="failed";v.jobId="";ClipStore.save(this,v);}}catch(Exception ignored){}}}
    private JSONObject request(String path,File upload,String id)throws Exception{
        if(cancelled.get()||!configured(this))throw new InterruptedException();
        HttpURLConnection c=(HttpURLConnection)new URL(BASE+path).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setInstanceFollowRedirects(false);c.setRequestProperty("Authorization","Bearer "+prefs(this).getString("title_token",""));c.setRequestProperty("User-Agent","ClassicfooVoiceRecorder/1.0");c.setRequestProperty("Accept","application/json");
        try{
            if(upload!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","audio/mp4");c.setRequestProperty("X-Recording-ID",id);c.setFixedLengthStreamingMode(upload.length());try(InputStream in=new FileInputStream(upload);OutputStream out=c.getOutputStream()){byte[] b=new byte[16384];for(int n;(n=in.read(b))!=-1;){if(cancelled.get())throw new InterruptedException();out.write(b,0,n);}}}
            int code=c.getResponseCode();
            if(code==404)return new JSONObject().put("status","missing");
            if(code==401||code==403)throw new SecurityException("auth");
            if(code<200||code>=300)throw new IOException("server");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];for(int n;(n=in.read(b))!=-1;){out.write(b,0,n);if(out.size()>32768)throw new IOException("large response");}return new JSONObject(out.toString(StandardCharsets.UTF_8.name()));}
        }finally{c.disconnect();}
    }
    private void process(ClipStore.Clip initial)throws Exception{
        String id=initial.id;ClipStore.Clip live=ClipStore.read(this,id);if(live==null||live.manualTitle)return;
        JSONObject response;
        if(!live.jobId.isEmpty())response=request("/api/title/"+live.jobId,null,id);
        else response=new JSONObject().put("status","missing");
        if("missing".equals(response.optString("status")))response=request("/api/title",ClipStore.audio(this,id),id);
        String job=response.optString("id",live.jobId);if(!job.matches("[a-f0-9-]{36}"))throw new IOException("response");
        synchronized(ClipStore.LOCK){live=ClipStore.read(this,id);if(live==null||live.manualTitle)return;live.jobId=job;live.titleState="generating";ClipStore.save(this,live);}
        for(int i=0;i<25;i++){
            if(cancelled.get()||!configured(this))throw new InterruptedException();
            String status=response.optString("status");
            if("done".equals(status)){
                String title=response.optString("title").trim();
                if(title.isEmpty()||title.length()>100||title.contains("\n"))throw new IOException("invalid title");
                synchronized(ClipStore.LOCK){live=ClipStore.read(this,id);if(live!=null&&!live.manualTitle&&job.equals(live.jobId)){live.title=title;live.titleState="done";live.jobId="";ClipStore.save(this,live);}}
                return;
            }
            if("error".equals(status)){setError(id,"server");return;}
            if("missing".equals(status)){synchronized(ClipStore.LOCK){live=ClipStore.read(this,id);if(live!=null&&!live.manualTitle){live.jobId="";ClipStore.save(this,live);}}throw new IOException("expired");}
            Thread.sleep(3000);response=request("/api/title/"+job,null,id);
        }
        throw new IOException("pending");
    }
}
