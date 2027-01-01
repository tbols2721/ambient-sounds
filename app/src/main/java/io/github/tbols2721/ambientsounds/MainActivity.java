package io.github.tbols2721.ambientsounds;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int INK=0xffebf2ef, MUTED=0xffa4b7b0, ACCENT=0xff94d8c5, PANEL=0xff1c2926, BACKGROUND=0xff101817;
    private Prefs prefs;
    private PlaybackService playback;
    private Button toggle;
    private TextView stateText,timerText;
    private boolean bound;
    private PlaybackService.State state=PlaybackService.State.IDLE;
    private final PlaybackService.Listener listener=(next,remaining)->{
        state=next;
        boolean on=next==PlaybackService.State.STARTING||next==PlaybackService.State.PLAYING||next==PlaybackService.State.FOCUS_PAUSED||next==PlaybackService.State.STOPPING;
        toggle.setText(on?"Stop":"Play");toggle.setEnabled(next!=PlaybackService.State.STOPPING);
        stateText.setText(next==PlaybackService.State.STARTING?"Starting sound":next==PlaybackService.State.PLAYING?"Playing":
                next==PlaybackService.State.FOCUS_PAUSED?"Paused by another audio app":
                next==PlaybackService.State.STOPPING?"Fading out":
                next==PlaybackService.State.ERROR?"Sound unavailable. Try again.":"Ready");
        timerText.setText(remaining>0?String.format(java.util.Locale.ROOT,"Stops in %d:%02d",remaining/60000,(remaining/1000)%60):"");
    };
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){playback=((PlaybackService.LocalBinder)b).service();playback.subscribe(listener);}
        public void onServiceDisconnected(ComponentName n){playback=null;listener.changed(PlaybackService.State.IDLE,0);}
    };
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=new Prefs(this);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BACKGROUND);
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(20),dp(22),dp(20),dp(24));
        // Respect system bars on edge-to-edge devices.
        content.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(dp(20)+bars.left,dp(22)+bars.top,dp(20)+bars.right,dp(24)+bars.bottom);
            }
            return insets;
        });
        scroll.addView(content);setContentView(scroll);
        TextView title=text("Ambient Sounds",30,INK);title.setTypeface(null,Typeface.BOLD);content.addView(title);
        TextView subtitle=text("A quieter background. No internet required.",15,MUTED);content.addView(subtitle);
        gap(content,22);
        toggle=new Button(this);toggle.setText("Play");toggle.setTextSize(23);toggle.setTextColor(BACKGROUND);
        toggle.setBackground(round(ACCENT,18));content.addView(toggle,new LinearLayout.LayoutParams(-1,dp(68)));
        toggle.setOnClickListener(v->{
            if(state==PlaybackService.State.STARTING||state==PlaybackService.State.PLAYING||state==PlaybackService.State.FOCUS_PAUSED||PlaybackService.active){
                startService(new Intent(this,PlaybackService.class).setAction(PlaybackService.STOP));
            }else{
                try{startForegroundService(new Intent(this,PlaybackService.class).setAction(PlaybackService.PLAY));}
                catch(RuntimeException ex){listener.changed(PlaybackService.State.ERROR,0);}
            }
        });
        stateText=text("Ready",15,MUTED);stateText.setGravity(Gravity.CENTER);content.addView(stateText);timerText=text("",14,ACCENT);timerText.setGravity(Gravity.CENTER);content.addView(timerText);
        gap(content,15);
        LinearLayout sounds=card(content,"Sound");
        RadioGroup choices=new RadioGroup(this);choices.setOrientation(RadioGroup.VERTICAL);
        for(Ambience.Sound s:Ambience.Sound.values()){
            RadioButton rb=new RadioButton(this);rb.setId(View.generateViewId());rb.setText(s.label);rb.setTextColor(INK);
            rb.setMinimumHeight(dp(48));rb.setTag(s);choices.addView(rb);
            if(s==prefs.sound())rb.setChecked(true);
        }
        choices.setOnCheckedChangeListener((g,id)->{View v=g.findViewById(id);if(v!=null&&v.getTag() instanceof Ambience.Sound){prefs.setSound((Ambience.Sound)v.getTag());refresh(false);}});
        sounds.addView(choices);
        gap(content,12);
        LinearLayout controls=card(content,"Sound controls");
        slider(controls,"Volume",100,prefs.volume(),false);
        slider(controls,"Bass",40,prefs.bass(),true);
        gap(content,12);
        LinearLayout timer=card(content,"Sleep timer");
        Spinner duration=new Spinner(this);
        String[] labels={"Off","15 minutes","30 minutes","60 minutes","120 minutes"};
        int[] minutes={0,15,30,60,120};
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        duration.setAdapter(adapter);duration.setMinimumHeight(dp(48));duration.setContentDescription("Sleep timer");
        for(int i=0;i<minutes.length;i++)if(minutes[i]==prefs.minutes())duration.setSelection(i,false);
        duration.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,int pos,long id){
                if(prefs.minutes()!=minutes[pos]){prefs.setMinutes(minutes[pos]);refresh(true);}
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });timer.addView(duration);
        gap(content,12);
        LinearLayout options=card(content,"Interruptions");
        Switch duck=new Switch(this);duck.setText("Lower volume when Android permits");duck.setTextColor(INK);duck.setChecked(prefs.duck());duck.setMinimumHeight(dp(48));
        duck.setOnCheckedChangeListener((v,checked)->prefs.setDuck(checked));
        options.addView(duck);options.addView(text("Default: pause for other audio. Changing this applies on your next play session. Headphone disconnect stops sound.",13,MUTED));
        gap(content,16);
        content.addView(text("Keep listening at a comfortable volume. Sound cannot guarantee privacy or hearing safety. No account, microphone, or network access.",13,MUTED));
    }
    private void slider(LinearLayout parent,String name,int max,int progress,boolean bass){
        TextView label=text(name+" · "+(bass?String.format(java.util.Locale.ROOT,"+%.1f dB",progress/10.0):progress+"%"),16,INK);parent.addView(label);
        SeekBar bar=new SeekBar(this);bar.setMax(max);bar.setProgress(progress);bar.setContentDescription(name);bar.setMinimumHeight(dp(48));parent.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){
                if(!user)return;
                if(bass)prefs.setBass(n);else prefs.setVolume(n);
                label.setText(name+" · "+(bass?String.format(java.util.Locale.ROOT,"+%.1f dB",n/10.0):n+"%"));refresh(false);
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
    }
    private LinearLayout card(LinearLayout parent,String title){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setBackground(round(PANEL,16));box.setPadding(dp(14),dp(14),dp(14),dp(14));
        parent.addView(box,new LinearLayout.LayoutParams(-1,-2));
        TextView heading=text(title,18,ACCENT);heading.setTypeface(null,Typeface.BOLD);box.addView(heading);
        return box;
    }
    private TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextColor(color);v.setTextSize(size);v.setPadding(0,dp(4),0,dp(4));return v;}
    private void gap(LinearLayout x,int height){x.addView(new View(this),new LinearLayout.LayoutParams(1,dp(height)));}
    private GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void refresh(boolean timer){if(playback!=null)playback.refreshSettings(timer);}
    @Override protected void onStart(){super.onStart();bound=bindService(new Intent(this,PlaybackService.class),connection,BIND_AUTO_CREATE);}
    @Override protected void onStop(){if(playback!=null)playback.unsubscribe(listener);if(bound)unbindService(connection);bound=false;playback=null;super.onStop();}
}
