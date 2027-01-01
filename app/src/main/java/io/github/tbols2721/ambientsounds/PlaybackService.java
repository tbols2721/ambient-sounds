package io.github.tbols2721.ambientsounds;

import android.app.*;
import android.content.*;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;

public final class PlaybackService extends Service {
    static final String PLAY="io.github.tbols2721.ambientsounds.PLAY";
    static final String STOP="io.github.tbols2721.ambientsounds.STOP";
    static final String CHANNEL="ambient-playback";
    static final int NOTIFICATION=1001;
    static volatile boolean active;
    enum State { IDLE, STARTING, PLAYING, SWITCH_FAILED, FOCUS_PAUSED, STOPPING, ERROR }
    interface Listener { void changed(State state, long remainingMs); }
    final class LocalBinder extends Binder {
        PlaybackService service(){return PlaybackService.this;}
    }
    private final LocalBinder binder=new LocalBinder();
    private final Handler main=new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private MediaSession session;
    private PowerManager.WakeLock wake;
    private AudioEngine engine;
    private State state=State.IDLE;
    private Listener listener;
    private boolean want,foreground,ducked,focusGranted;
    private final SessionPolicy policy=new SessionPolicy();
    private SessionPolicy.FocusSession focusSession;
    private final Runnable timer=new Runnable(){
        @Override public void run(){
            if(!want)return;
            if(policy.expired(SystemClock.elapsedRealtime())){requestStop(true);return;}
            if(listener!=null)listener.changed(state,remaining());
            main.postDelayed(this,1000);
        }
    };
    private final BroadcastReceiver noisy=new BroadcastReceiver(){
        @Override public void onReceive(Context c, Intent i){
            if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction()))requestStop(false);
        }
    };
    @Override public void onCreate(){
        super.onCreate();
        prefs=new Prefs(this);audio=getSystemService(AudioManager.class);
        NotificationManager notifications=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Background sound",NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null,null);channel.enableVibration(false);
        notifications.createNotificationChannel(channel);
        session=new MediaSession(this,"AmbientSounds");
        session.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){if(want&&foreground&&focusGranted)resumeIfReady();}
            @Override public void onPause(){requestStop(false);}
            @Override public void onStop(){requestStop(false);}
        },main);
        session.setSessionActivity(activity());
        session.setActive(false);
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AmbientSounds:Playback");
        wake.setReferenceCounted(false);
        IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy,filter);
    }
    @Override public IBinder onBind(Intent intent){return binder;}
    void subscribe(Listener l){listener=l;if(l!=null)l.changed(state,remaining());}
    void unsubscribe(Listener l){if(listener==l)listener=null;}
    long remaining(){return policy.remaining(SystemClock.elapsedRealtime());}
    @Override public int onStartCommand(Intent i,int flags,int startId){
        String action=i==null?null:i.getAction();
        if(PLAY.equals(action))begin();
        else if(STOP.equals(action))requestStop(true);
        else if(!want)stopSelf();
        return START_NOT_STICKY;
    }
    private void begin(){
        if(want||state==State.STOPPING)return;
        want=true; active=true; ducked=false;
        SessionPolicy.FocusSession token=policy.begin(prefs.duck(),SystemClock.elapsedRealtime(),prefs.minutes());
        focusSession=token;
        try{
            // Start FGS first; Android 15 targets may only request focus while
            // foreground/top. No background cold start or boot receiver.
            session.setActive(true);
            startForeground(NOTIFICATION,notification());foreground=true;
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(AudioEngine.ATTRIBUTES)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(!token.duckAllowed)
                    .setOnAudioFocusChangeListener(change->onFocus(token,change),main).build();
            focusGranted=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if(!focusGranted){fail();return;}
            resumeIfReady();
            main.removeCallbacks(timer);main.post(timer);
        }catch(RuntimeException ex){fail();}
    }
    private AudioEngine.Config currentConfig(){
        return new AudioEngine.Config(prefs.sound(),prefs.volume()/100.0*(ducked?0.25:1.0),prefs.bass()/10.0);
    }
    void refreshSettings(boolean resetTimer){
        if(!want)return;
        if(resetTimer)policy.setTimer(SystemClock.elapsedRealtime(),prefs.minutes());
        if(engine!=null&&engine.configure(currentConfig())&&focusGranted
                &&(state==State.PLAYING||state==State.SWITCH_FAILED||state==State.STARTING))state=State.STARTING;
        publish();
    }
    private void resumeIfReady(){
        if(!want||!focusGranted||engine!=null||state==State.STOPPING)return;
        if(policy.expired(SystemClock.elapsedRealtime())){requestStop(false);return;}
        try{
            if(!wake.isHeld())wake.acquire();
            AudioEngine next=new AudioEngine(this,currentConfig(),new AudioEngine.Completion(){
                public void started(AudioEngine opened,long selection){main.post(()->{
                    if(engine==opened&&want&&focusGranted&&state==State.STARTING&&opened.isCurrentSelection(selection)){
                        state=State.PLAYING;publish();
                    }
                });}
                public void switchFailed(AudioEngine opened,Ambience.Sound stillPlaying,long selection){main.post(()->{
                    if(engine==opened&&want&&focusGranted&&state==State.STARTING&&opened.isCurrentSelection(selection)){
                        // Keep the actual previous audio; make the selection and UI truthful.
                        prefs.setSound(stillPlaying);opened.configure(currentConfig());
                        state=State.SWITCH_FAILED;publish();
                    }
                });}
                public void finished(AudioEngine ended,boolean error){main.post(()->engineEnded(ended,error));}
            });
            engine=next;
            state=State.STARTING;next.start();publish();
        }catch(RuntimeException ex){fail();}
    }
    private void onFocus(SessionPolicy.FocusSession token,int change){
        if(!policy.isCurrent(token)||focusSession!=token)return;
        if(!want){if(state==State.STOPPING&&change<0&&engine!=null)engine.stopNow();return;}
        if(change==AudioManager.AUDIOFOCUS_GAIN){
            focusGranted=true;ducked=false;
            if(engine!=null)engine.configure(currentConfig());
            else resumeIfReady();
            return;
        }
        if(change==AudioManager.AUDIOFOCUS_LOSS){focusGranted=false;requestStop(false);return;}
        if(change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK&&token.duckAllowed){
            ducked=true;if(engine!=null)engine.configure(currentConfig());publish();return;
        }
        // Any unknown or transient focus loss pauses output without reacquiring.
        focusGranted=false;state=State.FOCUS_PAUSED;
        if(engine!=null)engine.stopNow();
        releaseWake();publish();
    }
    private void requestStop(boolean fade){
        want=false;active=false;policy.clearTimer();main.removeCallbacks(timer);
        if(engine!=null){
            if(state==State.STOPPING){if(!fade)engine.stopNow();return;}
            state=State.STOPPING;
            if(fade)engine.fade();else engine.stopNow();
            // A blocked output must never retain the wake lock indefinitely.
            final AudioEngine captured=engine;
            main.postDelayed(()->{if(engine==captured&&state==State.STOPPING){captured.stopNow();engine=null;finishStop(State.IDLE);}},2000);
            publish();
        }else finishStop(State.IDLE);
    }
    private void engineEnded(AudioEngine ended, boolean error){
        if(engine!=ended)return;
        engine=null;
        releaseWake();
        if(error){fail();return;}
        if(want&&state==State.FOCUS_PAUSED){
            if(focusGranted)resumeIfReady();else publish();
        }else finishStop(State.IDLE);
    }
    private void fail(){
        want=false;active=false;policy.clearTimer();main.removeCallbacks(timer);
        if(engine!=null){AudioEngine old=engine;engine=null;old.stopNow();}
        finishStop(State.ERROR);
    }
    private void releaseWake(){if(wake!=null&&wake.isHeld())wake.release();}
    private void finishStop(State next){
        want=false;active=false;focusGranted=false;ducked=false;state=next;
        main.removeCallbacks(timer);policy.invalidate();focusSession=null;
        if(focus!=null){try{audio.abandonAudioFocusRequest(focus);}catch(RuntimeException ignored){} focus=null;}
        releaseWake();
        if(foreground){stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;}
        if(session!=null)session.setActive(false);
        publish();stopSelf();
    }
    private PendingIntent activity(){
        return PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private PendingIntent stopIntent(){
        return PendingIntent.getService(this,2,new Intent(this,PlaybackService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private Notification notification(){
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(prefs.sound().label).setContentText(state==State.FOCUS_PAUSED?"Paused by another app":state==State.STARTING?"Starting sound":state==State.SWITCH_FAILED?"Sound unavailable. Previous sound playing.":"Ambient Sounds")
                .setOnlyAlertOnce(true).setOngoing(want).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(activity()).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop",stopIntent()).build())
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0)).build();
    }
    private void publish(){
        if(session!=null){
            int mediaState=(state==State.PLAYING||state==State.SWITCH_FAILED)?PlaybackState.STATE_PLAYING:
                    state==State.FOCUS_PAUSED?PlaybackState.STATE_PAUSED:state==State.STARTING?PlaybackState.STATE_BUFFERING:PlaybackState.STATE_STOPPED;
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,prefs.sound().label)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST,"Ambient Sounds").build());
            session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_STOP|
                    (state==State.FOCUS_PAUSED?PlaybackState.ACTION_PLAY:0))
                    .setState(mediaState,PlaybackState.PLAYBACK_POSITION_UNKNOWN,(state==State.PLAYING||state==State.SWITCH_FAILED)?1f:0f).build());
        }
        // Update the existing media-playback foreground notification with its same ID.
        if(foreground)startForeground(NOTIFICATION,notification());
        if(listener!=null)listener.changed(state,remaining());
    }
    @Override public void onDestroy(){
        want=false;active=false;policy.invalidate();focusSession=null;
        main.removeCallbacksAndMessages(null);
        if(engine!=null){engine.stopNow();engine=null;}
        releaseWake();
        if(focus!=null)try{audio.abandonAudioFocusRequest(focus);}catch(RuntimeException ignored){}
        try{unregisterReceiver(noisy);}catch(IllegalArgumentException ignored){}
        if(session!=null){session.setActive(false);session.release();}
        if(foreground)stopForeground(STOP_FOREGROUND_REMOVE);
        listener=null;
        super.onDestroy();
    }
}
