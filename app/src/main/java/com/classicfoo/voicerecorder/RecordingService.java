package com.classicfoo.voicerecorder;
import android.app.*;
import android.content.*;
import android.media.MediaRecorder;
import android.media.MediaMetadataRetriever;
import android.os.*;
import java.io.*;
import java.util.UUID;

public class RecordingService extends Service {
    static final String START="record.start",STOP="record.stop";
    static volatile boolean active=false;
    static volatile long startedElapsed=0;
    static volatile String error="";
    MediaRecorder recorder;
    String id;File temp;long startedWall;
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i==null){stopSelf();return START_NOT_STICKY;}
        if(STOP.equals(i.getAction())){finishRecording();return START_NOT_STICKY;}
        if(active)return START_NOT_STICKY;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("recording","Recording",NotificationManager.IMPORTANCE_LOW));
            PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,RecordingService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n=new Notification.Builder(this,"recording").setContentTitle("Recording audio").setContentText("Tap to return to Recorder").setSmallIcon(R.drawable.ic_recorder).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
            startForeground(17,n);error="";
            id=UUID.randomUUID().toString();temp=new File(ClipStore.dir(this),id+".part");
            recorder=Build.VERSION.SDK_INT>=31?new MediaRecorder(this):new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioChannels(1); recorder.setAudioSamplingRate(16000);recorder.setAudioEncodingBitRate(64000);
            recorder.setOutputFile(temp.getAbsolutePath());recorder.setOnErrorListener((r,w,e)->{error="Recorder stopped after a microphone error.";finishRecording();});
            recorder.prepare();recorder.start();startedWall=System.currentTimeMillis();startedElapsed=SystemClock.elapsedRealtime();active=true;
        }catch(Exception e){error="Could not start recording. Check microphone permission and available storage.";release();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
        return START_NOT_STICKY;
    }
    private void release(){if(recorder!=null){try{recorder.release();}catch(Exception ignored){}recorder=null;}active=false;}
    private void finishRecording(){
        if(recorder==null){stopSelf();return;}
        boolean stopped=false;try{recorder.stop();stopped=true;}catch(Exception e){error="Recording could not be finalised; an unfinished file was retained.";}finally{release();}
        if(stopped&&temp!=null&&temp.isFile())try{
            long duration;try(MediaMetadataRetriever m=new MediaMetadataRetriever()){m.setDataSource(temp.getAbsolutePath());duration=Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));}
            File f=ClipStore.audio(this,id);if(duration<=0)throw new IOException("save");
            // Save the intent to deliver before finalising the local audio.
            ClipStore.Clip clip=new ClipStore.Clip(id,startedWall,duration,temp.length());clip.autoSend=true;
            ClipStore.save(this,clip);if(!temp.renameTo(f))throw new IOException("save");
            DotSendJob.recoverNew(this);DotSendJob.schedule(this);TitleJob.schedule(this);
        }catch(Exception e){error="Recording could not be indexed; the source audio is retained.";}
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){if(recorder!=null)finishRecording();super.onDestroy();}
}
