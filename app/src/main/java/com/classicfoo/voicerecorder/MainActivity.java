package com.classicfoo.voicerecorder;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.text.*;
import java.util.*;

public class MainActivity extends Activity {
    static final int INK=0xff202020, MUTED=0xff666666, LINE=0xffdedede, RED=0xffae2b33;
    final Handler ui=new Handler(Looper.getMainLooper());
    List<ClipStore.Clip> clips=new ArrayList<>();
    LinearLayout root,rows;
    TextView network,clock,record,label,storage,dotStatus;
    MediaPlayer player;
    String playing="",lastSignature="";
    boolean requesting,startInFlight=false;
    final Runnable tick=new Runnable(){public void run(){refresh();ui.postDelayed(this,500);}};
    int dp(float n){return (int)(getResources().getDisplayMetrics().density*n+.5f);}
    TextView text(String s,int sp,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);return t;}
    TextView bold(String s,int sp){TextView t=text(s,sp,INK);t.setTypeface(null,Typeface.BOLD);return t;}
    LinearLayout linear(boolean vertical){LinearLayout l=new LinearLayout(this);l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);return l;}
    LinearLayout.LayoutParams wrap(){return new LinearLayout.LayoutParams(-2,-2);}
    LinearLayout.LayoutParams widthWeight(float w){return new LinearLayout.LayoutParams(0,-2,w);}
    GradientDrawable bg(int color,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    Button button(String s,boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextSize(14);b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setTextColor(primary?Color.WHITE:INK);b.setBackground(bg(primary?INK:Color.WHITE,primary?0:LINE,10));return b;}
    void line(LinearLayout l){View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    void gap(LinearLayout l,int h){l.addView(new View(this),new LinearLayout.LayoutParams(-1,dp(h)));}
    @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(Color.WHITE);getWindow().setNavigationBarColor(Color.WHITE);
        root=linear(true);root.setBackgroundColor(Color.WHITE);root.setPadding(dp(16),dp(12),dp(16),dp(10));root.setOnApplyWindowInsetsListener((v,i)->{int top=0,bottom=0;if(Build.VERSION.SDK_INT>=30){android.graphics.Insets sys=i.getInsets(WindowInsets.Type.systemBars());top=sys.top;bottom=sys.bottom;}else{top=i.getSystemWindowInsetTop();bottom=i.getSystemWindowInsetBottom();}v.setPadding(dp(16),dp(12)+top,dp(16),dp(10)+bottom);return i;});setContentView(root);
        LinearLayout header=linear(false);header.setGravity(Gravity.CENTER_VERTICAL);header.addView(bold("Recorder",27),widthWeight(1));network=text("",13,MUTED);network.setPadding(dp(6),0,dp(10),0);header.addView(network,wrap());Button menu=button("⋮",false);menu.setContentDescription("More options");menu.setOnClickListener(v->mainMenu(menu));header.addView(menu,new LinearLayout.LayoutParams(dp(44),dp(44)));root.addView(header);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout body=linear(true);body.setPadding(0,dp(16),0,dp(16));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout capture=linear(true);capture.setGravity(Gravity.CENTER);capture.setPadding(dp(12),dp(22),dp(12),dp(18));capture.setBackground(bg(Color.WHITE,LINE,15));
        clock=text("00:00",44,INK);clock.setTypeface(Typeface.MONOSPACE);capture.addView(clock,wrap());label=text("Automatically sent to Big Mac",14,MUTED);gap(capture,8);capture.addView(label,wrap());gap(capture,16);
        record=text("●",38,Color.WHITE);record.setGravity(Gravity.CENTER);record.setContentDescription("Start recording");record.setBackground(bg(RED,0,100));capture.addView(record,new LinearLayout.LayoutParams(dp(64),dp(64)));record.setOnClickListener(v->toggleRecording());gap(capture,8);capture.addView(text("Tap to record or save",14,MUTED),wrap());body.addView(capture);
        gap(body,22);
        LinearLayout heading=linear(false);heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(bold("Recordings",19),widthWeight(1));storage=text("",13,MUTED);heading.addView(storage,wrap());body.addView(heading);
        dotStatus=text("",13,MUTED);dotStatus.setPadding(0,dp(6),0,dp(6));body.addView(dotStatus);
        rows=linear(true);body.addView(rows);
        DotSendJob.recoverNew(this);refresh();TitleJob.schedule(this);DotSendJob.schedule(this);
    }
    @Override protected void onResume(){super.onResume();DotSendJob.recoverNew(this);ui.removeCallbacks(tick);ui.post(tick);TitleJob.schedule(this);DotSendJob.schedule(this);}
    @Override protected void onPause(){ui.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){ui.removeCallbacks(tick);stopPlayer();super.onDestroy();}
    boolean online(){ConnectivityManager m=getSystemService(ConnectivityManager.class);android.net.Network n=m.getActiveNetwork();NetworkCapabilities c=n==null?null:m.getNetworkCapabilities(n);return c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);}
    void refresh(){
        boolean active=RecordingService.active;
        if(active||!RecordingService.error.isEmpty())startInFlight=false;
        network.setText(online()?"Online":"Offline");
        clock.setText(active?digital(Math.max(0,SystemClock.elapsedRealtime()-RecordingService.startedElapsed)):"00:00");
        label.setText(active?"Recording…":startInFlight?"Starting microphone…":"Automatically sent to Big Mac");
        record.setText(active?"■":"●");record.setContentDescription(active?"Stop and save":"Start recording");
        if(!RecordingService.error.isEmpty()){toast(RecordingService.error);RecordingService.error="";}
        List<ClipStore.Clip> updated=ClipStore.list(this);
        StringBuilder sig=new StringBuilder();for(ClipStore.Clip c:updated)sig.append(c.id).append(c.title).append(c.titleState).append(c.target).append(c.dotState).append(c.dotElapsed).append(c.bytes);
        sig.append(active).append(online()).append(TitleJob.configured(this)).append(DotSendJob.status(this)).append(DotSendJob.pendingIds(this));
        if(!sig.toString().equals(lastSignature)){lastSignature=sig.toString();clips=updated;renderList();}
        if(online()&&TitleJob.configured(this))TitleJob.schedule(this);if(online()){DotSendJob.schedule(this);DotSendJob.pollReceipts(this,updated);}
    }
    static String digital(long ms){long s=ms/1000;return String.format(Locale.US,"%02d:%02d",s/60,s%60);}
    static String duration(long ms){long s=ms/1000,h=s/3600,m=(s/60)%60,ss=s%60;StringBuilder b=new StringBuilder();if(h>0)b.append(h).append(" hr ");if(m>0)b.append(m).append(" min ");if(ss>0||b.length()==0)b.append(ss).append(" sec");return b.toString().trim();}
    static String size(long n){if(n>=1_000_000_000)return String.format(Locale.US,"%.2f GB",n/1e9);if(n>=1_000_000)return String.format(Locale.US,"%.2f MB",n/1e6);if(n>=1000)return Math.round(n/1000.0)+" KB";return n+" B";}
    static String date(long ms){Calendar c=Calendar.getInstance(),d=Calendar.getInstance();d.setTimeInMillis(ms);String day;if(c.get(Calendar.YEAR)==d.get(Calendar.YEAR)&&c.get(Calendar.DAY_OF_YEAR)==d.get(Calendar.DAY_OF_YEAR))day="Today";else{c.add(Calendar.DAY_OF_YEAR,-1);day=c.get(Calendar.YEAR)==d.get(Calendar.YEAR)&&c.get(Calendar.DAY_OF_YEAR)==d.get(Calendar.DAY_OF_YEAR)?"Yesterday":new SimpleDateFormat("d MMM yyyy",Locale.getDefault()).format(new Date(ms));}return day+", "+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(ms)).toLowerCase(Locale.ROOT);}
    String dotDelivery(ClipStore.Clip c){
        if("sending".equals(c.dotState)||c.autoSend&&c.dotState.isEmpty()){
            if(!DotSendJob.configured(this))return "Waiting for setup";
            if(!online())return "Waiting for internet";
            return DotSendJob.active?"Sending…":"Queued for Big Mac";
        }
        switch(c.dotState){
            case "queued":return "Sent · Waiting for Big Mac";
            case "processing":return "Received · Processing…";
            case "complete":return "Completed"+(c.dotElapsed>=0?" · "+duration(c.dotElapsed):"");
            case "failed":return "Send failed · Original saved";
            case "unknown":return "Sent · Receipt unavailable";
            default:return c.target.isEmpty()?"Saved locally":"Previously sent to "+c.target;
        }
    }
    void renderList(){
        rows.removeAllViews();long total=0;
        for(ClipStore.Clip c:clips){
            total+=c.bytes;
            LinearLayout row=linear(false);row.setPadding(0,dp(12),0,dp(12));row.setGravity(Gravity.CENTER_VERTICAL);
            TextView play=text(playing.equals(c.id)?"■":"▶",19,INK);play.setGravity(Gravity.CENTER);play.setBackground(bg(0xfff5f5f5,0,24));
            play.setContentDescription((playing.equals(c.id)?"Stop ":"Play ")+c.title);play.setOnClickListener(v->play(c));
            row.addView(play,new LinearLayout.LayoutParams(dp(46),dp(46)));
            LinearLayout content=linear(true);content.setPadding(dp(12),0,dp(5),0);
            TextView title=bold(c.title,15);title.setMaxLines(2);content.addView(title);
            TextView meta=text(date(c.created)+" · "+duration(c.duration)+" · "+size(c.bytes),12,MUTED);meta.setPadding(0,dp(4),0,0);content.addView(meta);
            TextView delivery=text(dotDelivery(c),12,"failed".equals(c.dotState)?RED:MUTED);delivery.setPadding(0,dp(4),0,0);content.addView(delivery);
            content.setOnClickListener(v->play(c));row.addView(content,widthWeight(1));
            TextView more=text("⋮",24,INK);more.setGravity(Gravity.CENTER);more.setContentDescription("Options for "+c.title);more.setOnClickListener(v->clipMenu(more,c));row.addView(more,new LinearLayout.LayoutParams(dp(44),dp(48)));
            rows.addView(row);line(rows);
        }
        if(clips.isEmpty()){TextView empty=text("No recordings yet.",14,MUTED);empty.setGravity(Gravity.CENTER);empty.setPadding(0,dp(32),0,dp(32));rows.addView(empty);}
        storage.setText(clips.size()+" · "+size(total));
        String status=DotSendJob.status(this);
        if(!DotSendJob.configured(this))status="Set up automatic delivery";
        else if(!online())status="Offline · New recordings will send when connected";
        dotStatus.setText(status);dotStatus.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
        dotStatus.setOnClickListener(!DotSendJob.configured(this)?v->settings():null);
    }
    void mainMenu(View anchor){
        PopupMenu menu=new PopupMenu(this,anchor);
        menu.getMenu().add("Settings");
        boolean failed=false;for(DotSendJob.Batch b:DotSendJob.list(this))if("failed".equals(b.status))failed=true;
        if(failed){menu.getMenu().add("Retry failed sends");menu.getMenu().add("Clear failed sends");}
        if(clips.stream().anyMatch(c->"complete".equals(c.dotState)&&!DotSendJob.pending(this,c.id)))menu.getMenu().add("Delete completed recordings");
        menu.setOnMenuItemClickListener(item->{
            switch(item.getTitle().toString()){
                case "Settings":settings();break;
                case "Retry failed sends":DotSendJob.retry(this);refresh();break;
                case "Clear failed sends":new AlertDialog.Builder(this).setTitle("Clear failed sends?").setMessage("Recordings remain on this device.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{DotSendJob.cancelFailed(this);refresh();}).show();break;
                case "Delete completed recordings":ArrayList<String> ids=new ArrayList<>();for(ClipStore.Clip c:clips)if("complete".equals(c.dotState)&&!DotSendJob.pending(this,c.id))ids.add(c.id);confirmDelete(ids);break;
            }return true;
        });menu.show();
    }
    void clipMenu(View anchor,ClipStore.Clip c){
        PopupMenu menu=new PopupMenu(this,anchor);menu.getMenu().add("Rename");
        if(!DotSendJob.pending(this,c.id))menu.getMenu().add("Delete");
        menu.setOnMenuItemClickListener(item->{if("Rename".contentEquals(item.getTitle()))rename(c);else confirmDelete(new ArrayList<>(Collections.singletonList(c.id)));return true;});menu.show();
    }
    void toggleRecording(){if(RecordingService.active){startService(new Intent(this,RecordingService.class).setAction(RecordingService.STOP));return;}if(startInFlight||requesting)return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requesting=true;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},10);return;}
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!TitleJob.prefs(this).getBoolean("notification_asked",false)){TitleJob.prefs(this).edit().putBoolean("notification_asked",true).apply();requesting=true;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},11);return;}
        startRecording();
    }
    void startRecording(){stopPlayer();startInFlight=true;try{startForegroundService(new Intent(this,RecordingService.class).setAction(RecordingService.START));}catch(Exception e){startInFlight=false;toast("Could not start recording");}ui.postDelayed(()->{if(!RecordingService.active)startInFlight=false;refresh();},3000);}
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){super.onRequestPermissionsResult(req,p,g);requesting=false;if(req==10){if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)toggleRecording();else toast("Microphone permission is required to record.");}else if(req==11)startRecording();}
    void play(ClipStore.Clip c){if(RecordingService.active){toast("Stop recording before playback");return;}if(playing.equals(c.id)){stopPlayer();renderList();return;}stopPlayer();try{player=new MediaPlayer();player.setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build());player.setDataSource(ClipStore.audio(this,c.id).getAbsolutePath());player.setOnCompletionListener(p->{stopPlayer();renderList();});player.prepare();player.start();playing=c.id;renderList();}catch(Exception e){stopPlayer();toast("Could not play recording");}}
    void stopPlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}playing="";}
    void rename(ClipStore.Clip c){EditText field=new EditText(this);field.setSingleLine();field.setText(c.title);new AlertDialog.Builder(this).setTitle("Rename recording").setView(field).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{String s=field.getText().toString().trim();if(s.isEmpty()||s.length()>100){toast("Use a title between 1 and 100 characters");return;}try{ClipStore.rename(this,c.id,s);refresh();}catch(Exception e){toast("Could not rename recording");}}).show();}
    void confirmDelete(ArrayList<String> ids){
        if(ids.isEmpty())return;
        int unforwarded=0;long bytes=0;for(ClipStore.Clip c:clips)if(ids.contains(c.id)){if(!c.forwarded())unforwarded++;bytes+=c.bytes;}
        new AlertDialog.Builder(this).setTitle(ids.size()==1?"Delete recording?":"Delete "+ids.size()+" recordings?").setMessage("Free "+size(bytes)+". "+(unforwarded>0?"Some recordings have not been confirmed delivered. ":"")+"This removes the original from this device.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{stopPlayer();int removed=0;for(String id:ids)if(!DotSendJob.pending(this,id)&&ClipStore.remove(this,id))removed++;toast("Deleted "+removed+" recording(s)");refresh();}).show();
    }
    void settings(){
        LinearLayout l=linear(true);l.setPadding(dp(20),dp(8),dp(20),0);
        l.addView(text("New recordings are saved locally, transcribed and sent only to Big Mac automatically when you are online. Existing recordings stay as they are.",14,MUTED));
        gap(l,12);EditText token=new EditText(this);token.setSingleLine();token.setHint("Service access token");token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);token.setText(TitleJob.prefs(this).getString("title_token",""));l.addView(token);
        CheckBox titles=new CheckBox(this);titles.setText("Automatic recording titles");titles.setChecked(TitleJob.prefs(this).getBoolean("auto_titles",false));l.addView(titles);
        new AlertDialog.Builder(this).setTitle("Settings").setView(l).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
            String t=token.getText().toString().trim();if(t.length()<24){toast("Enter a valid service access token");return;}
            boolean changed=!t.equals(TitleJob.prefs(this).getString("title_token",""));
            TitleJob.prefs(this).edit().putString("title_token",t).putBoolean("auto_titles",titles.isChecked()).apply();
            DotSendJob.recoverNew(this);if(changed)DotSendJob.retry(this);DotSendJob.schedule(this);TitleJob.schedule(this);lastSignature="";refresh();
        }).show();
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
}
