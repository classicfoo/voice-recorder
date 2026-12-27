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
    final LinkedHashSet<String> selected=new LinkedHashSet<>();
    List<ClipStore.Clip> clips=new ArrayList<>();
    LinearLayout root,rows;
    TextView network,clock,record,label,storage,queue;
    Button send,delete,selectAll,forwarded;
    MediaPlayer player;
    String playing="",lastSignature="";
    boolean requesting,startInFlight=false,visible=false;
    java.util.concurrent.atomic.AtomicBoolean transcriptCancel;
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
        LinearLayout header=linear(false);header.setGravity(Gravity.CENTER_VERTICAL);header.addView(bold("Recorder",27),widthWeight(1));network=text("",13,MUTED);network.setPadding(dp(6),0,dp(10),0);header.addView(network,wrap());Button settings=button("Settings",false);settings.setOnClickListener(v->settings());header.addView(settings,wrap());root.addView(header);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout body=linear(true);body.setPadding(0,dp(16),0,dp(16));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout capture=linear(true);capture.setGravity(Gravity.CENTER);capture.setPadding(dp(12),dp(22),dp(12),dp(18));capture.setBackground(bg(Color.WHITE,LINE,15));
        clock=text("00:00",44,INK);clock.setTypeface(Typeface.MONOSPACE);capture.addView(clock,wrap());label=text("Saved on this device",14,MUTED);gap(capture,8);capture.addView(label,wrap());gap(capture,16);
        record=text("●",38,Color.WHITE);record.setGravity(Gravity.CENTER);record.setContentDescription("Start recording");record.setBackground(bg(RED,0,100));capture.addView(record,new LinearLayout.LayoutParams(dp(64),dp(64)));record.setOnClickListener(v->toggleRecording());gap(capture,8);capture.addView(text("Tap to record or save",14,MUTED),wrap());body.addView(capture);
        gap(body,22);LinearLayout title=linear(false);title.setGravity(Gravity.CENTER_VERTICAL);title.addView(bold("Recordings",19),widthWeight(1));selectAll=button("Select all",false);selectAll.setOnClickListener(v->{if(selected.size()==clips.size())selected.clear();else for(ClipStore.Clip c:clips)selected.add(c.id);renderList();});title.addView(selectAll,wrap());body.addView(title);
        LinearLayout stat=linear(false);stat.setGravity(Gravity.CENTER_VERTICAL);storage=text("",14,MUTED);stat.addView(storage,widthWeight(1));forwarded=button("Select forwarded",false);forwarded.setOnClickListener(v->{selected.clear();for(ClipStore.Clip c:clips)if(!c.target.isEmpty())selected.add(c.id);renderList();});stat.addView(forwarded,wrap());body.addView(stat);queue=text("",13,MUTED);queue.setPadding(0,dp(6),0,dp(6));body.addView(queue);rows=linear(true);body.addView(rows);
        gap(root,8);line(root);gap(root,8);LinearLayout actions=linear(false);delete=button("Delete",false);delete.setTextColor(RED);delete.setOnClickListener(v->confirmDelete());actions.addView(delete,widthWeight(1));View spacer=new View(this);actions.addView(spacer,new LinearLayout.LayoutParams(dp(10),1));send=button("Send recordings",true);send.setOnClickListener(v->chooseDestination());actions.addView(send,widthWeight(2));root.addView(actions);
        refresh();TitleJob.schedule(this);
    }
    @Override protected void onResume(){super.onResume();visible=true;ui.removeCallbacks(tick);ui.post(tick);TitleJob.schedule(this);}
    @Override protected void onPause(){visible=false;ui.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){if(transcriptCancel!=null)transcriptCancel.set(true);ui.removeCallbacks(tick);stopPlayer();super.onDestroy();}
    boolean online(){ConnectivityManager m=getSystemService(ConnectivityManager.class);android.net.Network n=m.getActiveNetwork();NetworkCapabilities c=n==null?null:m.getNetworkCapabilities(n);return c!=null&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);}
    void refresh(){
        boolean active=RecordingService.active;
        if(active||!RecordingService.error.isEmpty())startInFlight=false;
        network.setText(online()?"Online":"Offline");
        clock.setText(active?digital(Math.max(0,SystemClock.elapsedRealtime()-RecordingService.startedElapsed)):"00:00");
        label.setText(active?"Recording… saved when stopped":startInFlight?"Starting microphone…":"Saved on this device");
        record.setText(active?"■":"●");record.setContentDescription(active?"Stop and save":"Start recording");
        if(!RecordingService.error.isEmpty()){toast(RecordingService.error);RecordingService.error="";}
        List<ClipStore.Clip> updated=ClipStore.list(this);
        StringBuilder sig=new StringBuilder();for(ClipStore.Clip c:updated)sig.append(c.id).append(c.title).append(c.titleState).append(c.target).append(c.bytes);
        sig.append(active).append(online()).append(TitleJob.configured(this));
        if(!sig.toString().equals(lastSignature)){lastSignature=sig.toString();clips=updated;selected.retainAll(ids());renderList();}
        if(online()&&TitleJob.configured(this))TitleJob.schedule(this);
    }
    Set<String> ids(){Set<String> s=new HashSet<>();for(ClipStore.Clip c:clips)s.add(c.id);return s;}
    static String digital(long ms){long s=ms/1000;return String.format(Locale.US,"%02d:%02d",s/60,s%60);}
    static String duration(long ms){long s=ms/1000,h=s/3600,m=(s/60)%60,ss=s%60;StringBuilder b=new StringBuilder();if(h>0)b.append(h).append(" hr ");if(m>0)b.append(m).append(" min ");if(ss>0||b.length()==0)b.append(ss).append(" sec");return b.toString().trim();}
    static String size(long n){if(n>=1_000_000_000)return String.format(Locale.US,"%.2f GB",n/1e9);if(n>=1_000_000)return String.format(Locale.US,"%.2f MB",n/1e6);if(n>=1000)return Math.round(n/1000.0)+" KB";return n+" B";}
    static String date(long ms){Calendar c=Calendar.getInstance(),d=Calendar.getInstance();d.setTimeInMillis(ms);String day;if(c.get(Calendar.YEAR)==d.get(Calendar.YEAR)&&c.get(Calendar.DAY_OF_YEAR)==d.get(Calendar.DAY_OF_YEAR))day="Today";else{c.add(Calendar.DAY_OF_YEAR,-1);day=c.get(Calendar.YEAR)==d.get(Calendar.YEAR)&&c.get(Calendar.DAY_OF_YEAR)==d.get(Calendar.DAY_OF_YEAR)?"Yesterday":new SimpleDateFormat("d MMM yyyy",Locale.getDefault()).format(new Date(ms));}return day+"\n"+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(ms)).toLowerCase(Locale.ROOT);}
    void renderList(){
        rows.removeAllViews();long total=0,selBytes=0;int ready=0,forward=0;
        for(ClipStore.Clip c:clips){total+=c.bytes;if(selected.contains(c.id))selBytes+=c.bytes;if("done".equals(c.titleState))ready++;if(!c.target.isEmpty())forward++;
            LinearLayout row=linear(false);row.setPadding(0,dp(13),0,dp(13));row.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox check=new CheckBox(this);check.setChecked(selected.contains(c.id));check.setContentDescription("Select "+c.title);row.addView(check,new LinearLayout.LayoutParams(dp(36),-2));
            LinearLayout content=linear(true);LinearLayout top=linear(false);top.setGravity(Gravity.CENTER_VERTICAL);TextView title=bold(c.title,15);title.setMaxLines(2);top.addView(title,widthWeight(1));TextView status=text(!c.target.isEmpty()?"To "+c.target:"generating".equals(c.titleState)?"Titling…":TitleJob.configured(this)&&"pending".equals(c.titleState)?"Queued":"failed".equals(c.titleState)?"Title failed":"On device",12,MUTED);status.setPadding(dp(6),0,0,0);top.addView(status,wrap());content.addView(top);
            LinearLayout meta=linear(false);meta.setPadding(0,dp(7),0,0);
            TextView date=text(date(c.created),12,MUTED),dur=text(duration(c.duration),12,MUTED),sz=text(size(c.bytes),12,MUTED);sz.setGravity(Gravity.END);meta.addView(date,widthWeight(1.4f));meta.addView(dur,widthWeight(1.1f));meta.addView(sz,widthWeight(.8f));content.addView(meta);
            LinearLayout controls=linear(false);TextView play=text(playing.equals(c.id)?"Stop":"Play",14,INK);play.setPadding(0,dp(10),dp(24),dp(3));play.setOnClickListener(v->play(c));controls.addView(play,wrap());TextView rename=text("Rename",14,INK);rename.setPadding(0,dp(10),dp(20),dp(3));rename.setOnClickListener(v->rename(c));controls.addView(rename,wrap());if("failed".equals(c.titleState)){TextView retry=text("Retry title",14,INK);retry.setPadding(0,dp(10),0,dp(3));retry.setOnClickListener(v->{synchronized(ClipStore.LOCK){try{ClipStore.Clip l=ClipStore.read(this,c.id);if(l!=null&&!l.manualTitle){l.titleState="pending";l.jobId="";ClipStore.save(this,l);}}catch(Exception e){toast("Could not retry");}}TitleJob.schedule(this);refresh();});controls.addView(retry,wrap());}content.addView(controls);row.addView(content,widthWeight(1));
            check.setOnCheckedChangeListener((b,on)->{if(on)selected.add(c.id);else selected.remove(c.id);refreshActions();});title.setOnClickListener(v->check.setChecked(!check.isChecked()));rows.addView(row);line(rows);
        }
        if(clips.isEmpty()){TextView empty=text("No recordings yet. Tap Record to capture a thought.",14,MUTED);empty.setPadding(0,dp(16),0,dp(16));rows.addView(empty);}
        storage.setText(size(total)+" on device");queue.setText(TitleJob.configured(this)?"Automatic titles · "+ready+"/"+clips.size()+" titled"+(online()?"":" · paused offline"):"Automatic titles off · enable in Settings");forwarded.setEnabled(forward>0);refreshActions();
    }
    void refreshActions(){selected.retainAll(ids());boolean active=RecordingService.active;send.setEnabled(!selected.isEmpty()&&!active&&online());send.setAlpha(send.isEnabled()?1:.45f);send.setText(selected.isEmpty()?"Send recordings":"Send "+selected.size());delete.setEnabled(!selected.isEmpty()&&!active);delete.setAlpha(delete.isEnabled()?1:.45f);long n=0;for(ClipStore.Clip c:clips)if(selected.contains(c.id))n+=c.bytes;delete.setText(selected.isEmpty()?"Delete":"Delete · "+size(n));selectAll.setEnabled(!clips.isEmpty());selectAll.setText(!clips.isEmpty()&&selected.size()==clips.size()?"Deselect all":"Select all");}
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
    void confirmDelete(){if(selected.isEmpty())return;ArrayList<String> list=new ArrayList<>(selected);int unforwarded=0;long bytes=0;for(ClipStore.Clip c:clips)if(list.contains(c.id)){if(c.target.isEmpty())unforwarded++;bytes+=c.bytes;}
        new AlertDialog.Builder(this).setTitle("Delete "+list.size()+" recordings?").setMessage("Free "+size(bytes)+". "+(unforwarded>0?unforwarded+" have not been forwarded. ":"Confirm that the recipients received any important recordings. ")+"This removes the files from this device.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(dialog,w)->{stopPlayer();int removed=0;for(String id:list)if(ClipStore.remove(this,id))removed++;selected.clear();toast("Deleted "+removed+" recording(s)");refresh();}).show();}
    void chooseDestination(){if(!online()||selected.isEmpty()){toast("Connect to the internet and select recordings");return;}new AlertDialog.Builder(this).setTitle("Choose destination").setItems(new String[]{"ChatGPT","Big Mac (Dot)"},(d,i)->{if(i==0)share("ChatGPT",false);else{String mail=TitleJob.prefs(this).getString("dot_email","");if(mail.isEmpty()){new AlertDialog.Builder(this).setTitle("Share to Big Mac").setMessage("Big Mac cannot read M4A email attachments. Recorder will transcribe the selected audio on your private VPS and share the resulting text. Configure Dotmail in Settings for a directly addressed email draft.").setNegativeButton("Cancel",null).setNeutralButton("Settings",(x,y)->settings()).setPositiveButton("Share transcript",(x,y)->transcribeForDot(false)).show();}else transcribeForDot(true);}}).setNegativeButton("Cancel",null).show();}
    void transcribeForDot(boolean email){
        if(!online()){toast("Connect to the internet first");return;}
        if(TitleJob.prefs(this).getString("title_token","").trim().length()<24){
            new AlertDialog.Builder(this).setTitle("Voice-title service required").setMessage("Dotmail accepts text but not M4A. Enter the access token in Settings to transcribe the selected recordings before sharing.").setNegativeButton("Cancel",null).setPositiveButton("Settings",(d,w)->settings()).show();return;
        }
        ArrayList<String> chosen=new ArrayList<>(selected);if(chosen.isEmpty())return;
        new AlertDialog.Builder(this).setTitle("Prepare transcripts for Big Mac").setMessage("The selected recordings will be transcribed on your private VPS. Only the resulting text is passed to Big Mac in a draft for you to review. Original recordings stay on this device.").setNegativeButton("Cancel",null).setPositiveButton("Transcribe",(d,w)->prepareDot(chosen,email)).show();
    }
    void prepareDot(ArrayList<String> chosen,boolean email){
        if(transcriptCancel!=null&&!transcriptCancel.get()){toast("Transcription already running.");return;}
        java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean(false);transcriptCancel=cancel;
        ProgressDialog progress=new ProgressDialog(this);progress.setTitle("Preparing transcripts");progress.setMessage("Connecting to your VPS…");progress.setIndeterminate(true);progress.setCancelable(true);progress.setOnCancelListener(d->cancel.set(true));progress.show();
        new Thread(()->{
            try{
                TranscriptClient client=new TranscriptClient(this,cancel);
                StringBuilder body=new StringBuilder("Please summarise these transcribed voice recordings.\n");
                for(int i=0;i<chosen.size();i++){if(cancel.get())throw new InterruptedException();String id=chosen.get(i);ClipStore.Clip clip=ClipStore.read(this,id);if(clip==null)throw new java.io.IOException("A selected recording no longer exists.");String title=clip.title;int n=i+1;runOnUiThread(()->{if(progress.isShowing())progress.setMessage("Transcribing "+n+" of "+chosen.size()+": "+title);});
                    String transcript=client.transcript(id);body.append("\n--- ").append(title).append(" ---\n").append(transcript).append("\n");
                    if(body.length()>100000)throw new java.io.IOException("Select fewer recordings; the transcript is too long for one message.");
                }
                runOnUiThread(()->{if(progress.isShowing())progress.dismiss();transcriptCancel=null;if(!cancel.get()&&!isFinishing()&&!isDestroyed()&&visible)shareDotText(chosen,body.toString(),email);else if(!cancel.get())toast("Transcripts ready. Tap Send again to share.");});
            }catch(Exception ex){String message=ex instanceof InterruptedException||cancel.get()?"Transcription cancelled. Originals are retained.":(ex instanceof java.io.IOException&&ex.getMessage()!=null?ex.getMessage():"Couldn't prepare transcripts. Originals are retained.");runOnUiThread(()->{if(progress.isShowing())progress.dismiss();transcriptCancel=null;if(!isFinishing()&&!isDestroyed())toast(message);});}
        },"dot-transcription").start();
    }
    void shareDotText(ArrayList<String> chosen,String body,boolean email){
        Intent intent=new Intent(Intent.ACTION_SEND);intent.setType("text/plain");intent.putExtra(Intent.EXTRA_SUBJECT,"Voice recording transcripts");intent.putExtra(Intent.EXTRA_TEXT,body);
        if(email){intent.putExtra(Intent.EXTRA_EMAIL,new String[]{TitleJob.prefs(this).getString("dot_email","")});intent.setPackage("com.google.android.gm");}
        try{if(intent.getPackage()!=null&&intent.resolveActivity(getPackageManager())!=null)startActivity(intent);else{intent.setPackage(null);startActivity(Intent.createChooser(intent,"Share transcript with Big Mac"));}
            new AlertDialog.Builder(this).setTitle("Confirm handoff").setMessage("After sending the transcripts to Big Mac, mark them forwarded. Originals remain on your device.").setNegativeButton("Not yet",null).setPositiveButton("Mark forwarded",(d,w)->{for(String id:chosen)try{ClipStore.target(this,id,"Big Mac");}catch(Exception ignored){}selected.removeAll(chosen);refresh();}).show();
        }catch(Exception e){toast("No compatible share activity. Transcripts and originals remain on your device.");}
    }
    void share(String target,boolean email){ArrayList<String> chosen=new ArrayList<>(selected);ArrayList<Uri> uris=new ArrayList<>();StringBuilder names=new StringBuilder();long bytes=0;for(ClipStore.Clip c:clips)if(chosen.contains(c.id)){uris.add(AudioProvider.uri(c.id));names.append("\n").append(c.title);bytes+=c.bytes;}
        if(uris.isEmpty())return;if(!email&&bytes>5*1024*1024L)toast("Large audio attachments may exceed ChatGPT mobile limits.");if(uris.size()>20){toast("Select 20 recordings or fewer");return;}
        Intent intent=new Intent(uris.size()==1?Intent.ACTION_SEND:Intent.ACTION_SEND_MULTIPLE);intent.setType("audio/mp4");intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);ClipData data=ClipData.newUri(getContentResolver(),"Voice recording",uris.get(0));for(int i=1;i<uris.size();i++)data.addItem(new ClipData.Item(uris.get(i)));intent.setClipData(data);
        if(uris.size()==1)intent.putExtra(Intent.EXTRA_STREAM,uris.get(0));else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris);
        intent.putExtra(Intent.EXTRA_SUBJECT,"Voice recordings");intent.putExtra(Intent.EXTRA_TEXT,"Please transcribe and summarise these recordings:"+names);
        if(email){intent.putExtra(Intent.EXTRA_EMAIL,new String[]{TitleJob.prefs(this).getString("dot_email","")});intent.setPackage("com.google.android.gm");}
        else if("ChatGPT".equals(target))intent.setPackage("com.openai.chatgpt");
        try{if(intent.getPackage()!=null&&intent.resolveActivity(getPackageManager())!=null)startActivity(intent);else {intent.setPackage(null);startActivity(Intent.createChooser(intent,"Share recordings with "+target));}
            // Android cannot confirm delivery from a share intent. User acknowledges after review.
            new AlertDialog.Builder(this).setTitle("Confirm handoff").setMessage("After the files have been sent to "+target+", mark these recordings as forwarded. They will remain on this device.").setNegativeButton("Not yet",null).setPositiveButton("Mark forwarded",(d,w)->{for(String id:chosen)try{ClipStore.target(this,id,target);}catch(Exception ignored){}selected.removeAll(chosen);refresh();}).show();
        }catch(Exception e){toast("No compatible share activity. Files remain on your device.");}
    }
    void settings(){LinearLayout l=linear(true);l.setPadding(dp(20),dp(8),dp(20),0);TextView note=text("Automatic titles upload eligible recordings to your own voice-title server for transcription. The first three minutes are transcribed for naming (up to 10 MB per file). The transcript is sent to Codex. Nothing is automatically sent to ChatGPT or Big Mac.",14,MUTED);l.addView(note);CheckBox enabled=new CheckBox(this);enabled.setText("Generate titles automatically when online");enabled.setChecked(TitleJob.prefs(this).getBoolean("auto_titles",false));l.addView(enabled);EditText token=new EditText(this);token.setSingleLine();token.setHint("Voice-title service access token");token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);token.setText(TitleJob.prefs(this).getString("title_token",""));l.addView(token);gap(l,8);EditText mail=new EditText(this);mail.setSingleLine();mail.setHint("Your Dotmail address (optional)");mail.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);mail.setText(TitleJob.prefs(this).getString("dot_email",""));l.addView(mail);new AlertDialog.Builder(this).setTitle("Settings").setView(l).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{String t=token.getText().toString().trim(),m=mail.getText().toString().trim();if(!m.isEmpty()&&!android.util.Patterns.EMAIL_ADDRESS.matcher(m).matches()){toast("Invalid Dotmail address");return;}if(enabled.isChecked()&&t.length()<24){toast("Enter your title-service access token first");return;}TitleJob.prefs(this).edit().putString("title_token",t).putBoolean("auto_titles",enabled.isChecked()).putString("dot_email",m).apply();TitleJob.schedule(this);refresh();}).show();}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
}
