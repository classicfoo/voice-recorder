package com.classicfoo.voicerecorder;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

final class TranscriptClient {
    private final Context context;
    private final AtomicBoolean cancelled;
    TranscriptClient(Context c,AtomicBoolean cancelled){this.context=c.getApplicationContext();this.cancelled=cancelled;}
    private void check()throws InterruptedIOException{if(cancelled.get()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    private JSONObject request(String verb,String path,File upload,String id)throws Exception{
        check();
        String token=TitleJob.prefs(context).getString("title_token","").trim();
        if(token.length()<24)throw new IOException("Enter your voice-title service token in Settings.");
        HttpURLConnection c=(HttpURLConnection)new URL(TitleJob.BASE+path).openConnection();
        c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setInstanceFollowRedirects(false);c.setRequestMethod(verb);
        c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("User-Agent","ClassicfooVoiceRecorder/1.1");c.setRequestProperty("Accept","application/json");
        try{
            if(upload!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","audio/mp4");c.setRequestProperty("X-Recording-ID",id);c.setFixedLengthStreamingMode(upload.length());
                try(InputStream in=new FileInputStream(upload);OutputStream out=c.getOutputStream()){
                    byte[] b=new byte[16384];for(int n;(n=in.read(b))!=-1;){check();out.write(b,0,n);}
                }
            }
            int code=c.getResponseCode();if(code==404)return new JSONObject().put("status","missing");
            if(code==401||code==403)throw new IOException("Check your voice-title service access token.");
            if(code==503||code==429)throw new IOException("The transcription service is busy. Please try again shortly.");
            if(code<200||code>=300)throw new IOException("Transcription service is unavailable.");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;){out.write(b,0,n);if(out.size()>450000)throw new IOException("Transcript exceeds safe message size.");}
                return new JSONObject(out.toString(StandardCharsets.UTF_8.name()));
            }
        }finally{c.disconnect();}
    }
    String transcript(String clipId)throws Exception{
        ClipStore.Clip v=ClipStore.read(context,clipId);
        if(v==null)throw new IOException("Recording no longer exists.");
        if(!v.transcript.isEmpty())return v.transcript;
        if(v.bytes>10*1024*1024L||v.duration>1200_000L)throw new IOException("Select recordings under 10 MB and 20 minutes for transcription.");
        String job=v.transcriptJob;
        if(!job.matches("[a-f0-9-]{36}")){
            job=UUID.randomUUID().toString();
            synchronized(ClipStore.LOCK){v=ClipStore.read(context,clipId);if(v==null)throw new IOException("Recording no longer exists.");v.transcriptJob=job;ClipStore.save(context,v);}
        }
        JSONObject result=request("GET","/api/transcript/"+job,null,job);
        if("missing".equals(result.optString("status"))||"error".equals(result.optString("status")))result=request("POST","/api/transcript",ClipStore.audio(context,clipId),job);
        for(int i=0;i<240;i++){
            check();String status=result.optString("status");
            if("done".equals(status)){
                String t=result.optString("transcript","").trim();if(t.isEmpty()||t.length()>100000)throw new IOException("No readable speech transcript returned.");
                synchronized(ClipStore.LOCK){v=ClipStore.read(context,clipId);if(v==null)throw new IOException("Recording no longer exists.");v.transcript=t;v.transcriptJob="";ClipStore.save(context,v);}
                try{request("DELETE","/api/transcript/"+job,null,job);}catch(Exception ignored){}
                return t;
            }
            if("error".equals(status))throw new IOException("Could not transcribe the recording. The original is still on your device.");
            if("missing".equals(status))throw new IOException("The transcription job expired. Please try again.");
            Thread.sleep(3000);result=request("GET","/api/transcript/"+job,null,job);
        }
        throw new IOException("Transcription is still running. Try Send again later.");
    }
}
