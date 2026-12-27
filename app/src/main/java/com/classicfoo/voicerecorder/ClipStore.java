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
        boolean manualTitle=false;
        Clip(String id,long created,long duration,long bytes){this.id=id;this.created=created;this.duration=duration;this.bytes=bytes;this.title="Recording "+new java.text.SimpleDateFormat("d MMM HH:mm",Locale.getDefault()).format(new Date(created));}
        JSONObject json()throws Exception {return new JSONObject().put("id",id).put("title",title).put("created",created).put("duration",duration).put("bytes",bytes).put("target",target).put("titleState",titleState).put("jobId",jobId).put("manualTitle",manualTitle).put("transcript",transcript).put("transcriptJob",transcriptJob);}
    }
    static File dir(Context c){File f=new File(c.getFilesDir(),"recordings");if(!f.exists())f.mkdirs();return f;}
    static boolean valid(String id){return id!=null&&id.matches("[0-9a-f-]{36}");}
    static File audio(Context c,String id){if(!valid(id))throw new IllegalArgumentException("bad recording id");return new File(dir(c),id+".m4a");}
    static File meta(Context c,String id){if(!valid(id))throw new IllegalArgumentException("bad recording id");return new File(dir(c),id+".json");}
    static void save(Context c,Clip v)throws Exception{synchronized(LOCK){AtomicFile f=new AtomicFile(meta(c,v.id));FileOutputStream out=f.startWrite();try{out.write(v.json().toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(out);}catch(Exception e){f.failWrite(out);throw e;}}}
    static Clip read(Context c,String id){synchronized(LOCK){try{File a=audio(c,id);if(!a.isFile())return null;JSONObject o=new JSONObject(new String(new AtomicFile(meta(c,id)).readFully(),StandardCharsets.UTF_8));Clip v=new Clip(id,o.getLong("created"),o.getLong("duration"),a.length());v.title=o.getString("title");v.target=o.optString("target");v.titleState=o.optString("titleState","pending");v.jobId=o.optString("jobId");v.manualTitle=o.optBoolean("manualTitle");v.transcript=o.optString("transcript");v.transcriptJob=o.optString("transcriptJob");return v;}catch(Exception e){return null;}}}
    static List<Clip> list(Context c){synchronized(LOCK){List<Clip> out=new ArrayList<>();File[] files=dir(c).listFiles((d,n)->n.endsWith(".m4a"));if(files!=null)for(File a:files){String id=a.getName().substring(0,a.getName().length()-4);if(!valid(id))continue;Clip v=read(c,id);if(v==null){try(MediaMetadataRetriever m=new MediaMetadataRetriever()){m.setDataSource(a.getAbsolutePath());long duration=Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));if(duration<=0)continue;v=new Clip(id,a.lastModified(),duration,a.length());save(c,v);}catch(Exception ex){continue;}}out.add(v);}out.sort((a,b)->Long.compare(b.created,a.created));return out;}}
    static boolean remove(Context c,String id){synchronized(LOCK){File a=audio(c,id);if(a.exists()&&!a.delete())return false;new AtomicFile(meta(c,id)).delete();File d=new File(c.getFilesDir(),"transcript-parts/"+id);File[] files=d.listFiles();if(files!=null)for(File f:files)f.delete();d.delete();return true;}}
    static void target(Context c,String id,String target)throws Exception{synchronized(LOCK){Clip v=read(c,id);if(v!=null){v.target=target;save(c,v);}}}
    static void rename(Context c,String id,String title)throws Exception{synchronized(LOCK){Clip v=read(c,id);if(v!=null){v.title=title;v.manualTitle=true;v.titleState="done";v.jobId="";save(c,v);}}}
}
