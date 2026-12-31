package com.classicfoo.voicerecorder;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaCodec;
import android.util.AtomicFile;
import java.nio.ByteBuffer;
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
        if(v.duration>4*3600_000L||v.bytes>128*1024*1024L)throw new IOException("Recording exceeds the 4 hours / 128 MB safety limit. Original retained.");
        String t;
        if(v.bytes>10*1024*1024L||v.duration>1200_000L){
            t=longTranscript(v);
        }else{
            String job=v.transcriptJob;
            if(!job.matches("[a-f0-9-]{36}")){
                job=UUID.randomUUID().toString();
                synchronized(ClipStore.LOCK){v=ClipStore.read(context,clipId);if(v==null)throw new IOException("Recording no longer exists.");v.transcriptJob=job;ClipStore.save(context,v);}
            }
            t=transcribeFile(ClipStore.audio(context,clipId),job,false);
        }
        if(t.isEmpty())throw new IOException("No readable speech transcript returned.");
        if(t.codePointCount(0,t.length())>256000)throw new IOException("Prompt is too large (over 256,000 characters). Original retained.");
        String finishedJob;
        synchronized(ClipStore.LOCK){v=ClipStore.read(context,clipId);if(v==null)throw new IOException("Recording no longer exists.");v.transcript=t;finishedJob=v.transcriptJob;v.transcriptJob="";ClipStore.save(context,v);}
        if(!finishedJob.isEmpty())try{request("DELETE","/api/transcript/"+finishedJob,null,finishedJob);}catch(Exception ignored){}
        File dir=new File(context.getFilesDir(),"transcript-parts/"+clipId);
        File[] parts=dir.listFiles();if(parts!=null)for(File p:parts)p.delete();dir.delete();
        return t;
    }
    private String longTranscript(ClipStore.Clip clip)throws Exception{
        File dir=new File(context.getFilesDir(),"transcript-parts/"+clip.id);if(!dir.exists()&&!dir.mkdirs())throw new IOException("Couldn't prepare transcript parts.");
        File input=ClipStore.audio(context,clip.id);
        StringBuilder all=new StringBuilder();MediaExtractor ex=new MediaExtractor();MediaMuxer mux=null;File temp=null;
        try{
            ex.setDataSource(input.getAbsolutePath());
            MediaFormat format=null;
            for(int i=0;i<ex.getTrackCount();i++){MediaFormat f=ex.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith("audio/")){ex.selectTrack(i);format=f;break;}}
            if(format==null)throw new IOException("No audio track found.");
            ByteBuffer buffer=ByteBuffer.allocate(1024*1024);
            int index=0;
            while(ex.getSampleTime()>=0){
                check();long first=ex.getSampleTime(),bytes=0;
                temp=File.createTempFile("recorder-chunk-",".m4a",context.getCacheDir());
                mux=new MediaMuxer(temp.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int track=mux.addTrack(format);mux.start();
                while(ex.getSampleTime()>=0){
                    check();long stamp=ex.getSampleTime();
                    if(bytes>0&&(stamp-first>=480_000_000L||bytes>=5*1024*1024L))break;
                    buffer.clear();int n=ex.readSampleData(buffer,0);if(n<0)break;
                    MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();info.set(0,n,stamp-first,MediaCodec.BUFFER_FLAG_KEY_FRAME);
                    mux.writeSampleData(track,buffer,info);bytes+=n;ex.advance();
                }
                mux.stop();mux.release();mux=null;
                if(bytes==0)break;
                String job=UUID.nameUUIDFromBytes((clip.id+":audio-part-v1:"+index).getBytes(StandardCharsets.UTF_8)).toString();
                AtomicFile cached=new AtomicFile(new File(dir,index+".txt"));
                String text;
                if(cached.getBaseFile().exists())text=new String(cached.readFully(),StandardCharsets.UTF_8);
                else{
                    text=transcribeFile(temp,job,true);
                    FileOutputStream out=cached.startWrite();try{out.write(text.getBytes(StandardCharsets.UTF_8));cached.finishWrite(out);}catch(Exception e){cached.failWrite(out);throw e;}
                    try{request("DELETE","/api/transcript/"+job,null,job);}catch(Exception ignored){}
                }
                temp.delete();temp=null;index++;
                if(!text.isEmpty()){if(all.length()>0)all.append(' ');all.append(text);}
                if(all.codePointCount(0,all.length())>256000)throw new IOException("Prompt is too large (over 256,000 characters). Original retained.");
            }
        }finally{if(mux!=null)try{mux.release();}catch(Exception ignored){}if(temp!=null)temp.delete();ex.release();}
        return all.toString();
    }
    private String transcribeFile(File audio,String job,boolean allowSilence)throws Exception{
        JSONObject result=request("GET","/api/transcript/"+job,null,job);
        if("missing".equals(result.optString("status"))||"error".equals(result.optString("status")))result=request("POST","/api/transcript",audio,job);
        for(int i=0;i<240;i++){
            check();String status=result.optString("status");
            if("done".equals(status)){
                String t=result.optString("transcript","").trim();if(t.isEmpty()||t.length()>100000)throw new IOException("No readable speech transcript returned.");
                return t;
            }
            if("error".equals(status)){
                if("no-speech".equals(result.optString("error"))){if(allowSilence)return "";throw new IOException("No readable speech transcript returned.");}
                if("recording-over-20-minutes".equals(result.optString("error")))throw new IOException("Recording part is too long. Original retained.");
                throw new IOException("Transcription temporarily failed. Original retained; will retry.");
            }
            if("missing".equals(status))throw new IOException("The transcription job expired. Please try again.");
            Thread.sleep(3000);result=request("GET","/api/transcript/"+job,null,job);
        }
        throw new IOException("Transcription is still running. Will retry automatically.");
    }
}
