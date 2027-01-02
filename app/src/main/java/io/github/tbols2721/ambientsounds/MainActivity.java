package io.github.tbols2721.ambientsounds;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.EnumMap;
import java.util.Locale;

/** Native, quiet cockpit UI; all playback and preferences remain owned by the existing service. */
public final class MainActivity extends Activity {
    private static final int BACKGROUND=0xff111214, PANEL=0xff1c1e21, PANEL_TOP=0xff25272b,
            BORDER=0xff454850, CONTROL_BORDER=0xff6b6f77, INK=0xfff4f4f5, MUTED=0xffb4b7bd, ACCENT=0xfff06b73,
            CRIMSON=0xffad2635, CRIMSON_DARK=0xff8e1b2a, TRACK=0xff71757d;
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private static final Typeface NUMERIC=Typeface.create("monospace",Typeface.NORMAL);
    private final EnumMap<SoundLibrary.Category,Button> categoryButtons=new EnumMap<>(SoundLibrary.Category.class);
    private Prefs prefs;
    private PlaybackService playback;
    private Button toggle,favoritePin,favoriteShortcut;
    private TextView selectedSound,stateText,timerText;
    private View statusLight;
    private boolean bound;
    private PlaybackService.State state=PlaybackService.State.IDLE;
    private PlaybackService.State renderedState;

    private final PlaybackService.Listener listener=(next,remaining)->{
        state=next;
        boolean running=next==PlaybackService.State.STARTING||next==PlaybackService.State.PLAYING||
                next==PlaybackService.State.SWITCH_FAILED||next==PlaybackService.State.FOCUS_PAUSED||next==PlaybackService.State.STOPPING;
        if(toggle!=null && renderedState!=next){
            // Stop ends the session; don't mislabel it as a persistent manual pause.
            toggle.setText(running?"Stop":"Play");
            toggle.setEnabled(next!=PlaybackService.State.STOPPING);
            toggle.setBackground(running?transportBackground(false):transportBackground(true));
            toggle.setCompoundDrawablesRelative(
                    glyph(running?R.drawable.ic_stop:R.drawable.ic_play,20,INK),null,null,null);
        }
        if(stateText!=null && renderedState!=next)stateText.setText(next==PlaybackService.State.STARTING?"Preparing sound":
                next==PlaybackService.State.PLAYING?"Playing":
                next==PlaybackService.State.SWITCH_FAILED?"Sound unavailable. Previous sound playing.":
                next==PlaybackService.State.FOCUS_PAUSED?"Paused by another audio app":
                next==PlaybackService.State.STOPPING?"Fading out":
                next==PlaybackService.State.ERROR?"Sound unavailable. Try again.":"Ready");
        if(statusLight!=null && renderedState!=next)statusLight.setBackground(round((next==PlaybackService.State.PLAYING||next==PlaybackService.State.SWITCH_FAILED)?ACCENT:TRACK,8,0));
        if(next==PlaybackService.State.SWITCH_FAILED&&selectedSound!=null&&
                !prefs.sound().label.contentEquals(selectedSound.getText())){
            // Service reverted to the actual prior sound. Keep any pinned
            // favorite; only the current selection follows that rollback.
            updateSelection(prefs.sound());
        }
        renderedState=next;
        if(timerText!=null){
            boolean visible=remaining>0;
            timerText.setVisibility(visible?View.VISIBLE:View.GONE);
            timerText.setText(visible?String.format(Locale.ROOT,"Stops in %d:%02d",remaining/60000,(remaining/1000)%60):"");
        }
    };
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){playback=((PlaybackService.LocalBinder)b).service();playback.subscribe(listener);}
        public void onServiceDisconnected(ComponentName n){playback=null;listener.changed(PlaybackService.State.IDLE,0);}
    };

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=new Prefs(this);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setClipToPadding(false);
        LinearLayout content=vertical();
        content.setPadding(dp(16),dp(12),dp(16),dp(20));
        content.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(dp(16)+bars.left,dp(12)+bars.top,dp(16)+bars.right,dp(20)+bars.bottom);
            }
            return insets;
        });
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        setContentView(scroll);

        LinearLayout header=horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("Ambient Sounds",23,INK,MEDIUM);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        favoritePin=new Button(this);
        favoritePin.setAllCaps(false);favoritePin.setText("");
        favoritePin.setContentDescription("Pin current sound as favorite");
        favoritePin.setPadding(dp(11),dp(11),dp(11),dp(11));
        favoritePin.setMinimumWidth(dp(48));favoritePin.setMinWidth(dp(48));
        favoritePin.setMinimumHeight(dp(48));favoritePin.setMinHeight(dp(48));
        favoritePin.setBackground(favoriteBackground());
        favoritePin.setCompoundDrawablesRelative(glyph(R.drawable.ic_star_outline,24,MUTED),null,null,null);
        favoritePin.setOnClickListener(v->pinCurrent());
        header.addView(favoritePin,new LinearLayout.LayoutParams(dp(48),dp(48)));
        content.addView(header);
        favoriteShortcut=new Button(this);
        favoriteShortcut.setAllCaps(false);favoriteShortcut.setTextColor(INK);
        favoriteShortcut.setTypeface(MEDIUM);favoriteShortcut.setTextSize(14);
        favoriteShortcut.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        favoriteShortcut.setPadding(dp(12),dp(6),dp(12),dp(6));
        favoriteShortcut.setMinimumHeight(dp(48));favoriteShortcut.setMinHeight(dp(48));
        favoriteShortcut.setCompoundDrawablePadding(dp(8));
        favoriteShortcut.setBackground(favoriteBackground());
        favoriteShortcut.setCompoundDrawablesRelative(glyph(R.drawable.ic_star_filled,19,ACCENT),null,null,null);
        favoriteShortcut.setOnClickListener(v->{Ambience.Sound favorite=prefs.favorite();if(favorite!=null)chooseSound(favorite);else updateFavorite();});
        favoriteShortcut.setVisibility(View.GONE);
        LinearLayout.LayoutParams favoriteParams=new LinearLayout.LayoutParams(-1,-2);
        favoriteParams.topMargin=dp(6);content.addView(favoriteShortcut,favoriteParams);
        gap(content,10);

        // At landscape/tablet widths use two equal panels. At large text
        // scales retain a single vertically scrollable column.
        boolean wide=getResources().getConfiguration().screenWidthDp>=600 &&
                getResources().getConfiguration().fontScale<=1.25f;
        LinearLayout dashboard=wide?horizontal():vertical();
        dashboard.setGravity(Gravity.TOP);
        content.addView(dashboard,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout left=vertical(),right=vertical();
        if(wide){
            LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(0,-2,1);
            l.setMarginEnd(dp(12));dashboard.addView(left,l);
            dashboard.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        }else{
            dashboard.addView(left,new LinearLayout.LayoutParams(-1,-2));
            dashboard.addView(right,new LinearLayout.LayoutParams(-1,-2));
        }
        transport(left);
        gap(left,10);
        sounds(left);
        gap(left,10);
        mix(right);
        gap(right,10);
        timer(right);
        gap(right,10);
        interruptions(right);
        gap(right,8);
        LinearLayout about=card(right,false);
        about.addView(section("ABOUT"));
        Button changes=new Button(this);
        changes.setText("What's new");changes.setAllCaps(false);
        changes.setTextColor(INK);changes.setTextSize(16);
        changes.setMinHeight(dp(48));changes.setMinimumHeight(dp(48));
        changes.setBackground(choiceBackground());
        changes.setOnClickListener(v->showChangelog());
        about.addView(changes,new LinearLayout.LayoutParams(-1,-2));
        TextView safety=text("Listen at a comfortable volume. External warnings may be harder to hear.",12,MUTED,Typeface.DEFAULT);
        safety.setPadding(dp(2),dp(3),dp(2),dp(6));right.addView(safety);
        updateSelection(prefs.sound());
        listener.changed(PlaybackService.State.IDLE,0);
    }

    private void showChangelog(){
        ScrollView scroll=new ScrollView(this);
        LinearLayout content=vertical();
        content.setPadding(dp(20),dp(10),dp(20),dp(16));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        content.addView(text("Changes in this Android build. Works offline.",16,INK,Typeface.DEFAULT));
        try {
            var releases=Changelog.load(this);
            for(var release:releases){
                gap(content,12);
                TextView heading=text(release.version()+" · "+release.date(),18,INK,MEDIUM);
                if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
                content.addView(heading);
                for(String change:release.changes()){
                    gap(content,6);content.addView(text(change,16,INK,Typeface.DEFAULT));
                }
            }
            if(releases.isEmpty())content.addView(text("No Android changes are listed.",16,INK,Typeface.DEFAULT));
        } catch(Exception unavailable){
            content.addView(text("The bundled changelog is unavailable in this build.",16,INK,Typeface.DEFAULT));
        }
        gap(content,12);
        content.addView(text("Dates record changes, not publication times.",14,MUTED,Typeface.DEFAULT));
        new AlertDialog.Builder(this).setTitle("What's new").setView(scroll)
                .setPositiveButton("Close",null).show();
    }

    private void transport(LinearLayout parent){
        LinearLayout box=card(parent,true);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        selectedSound=text(prefs.sound().label,22,INK,MEDIUM);
        selectedSound.setGravity(Gravity.CENTER);
        box.addView(selectedSound,new LinearLayout.LayoutParams(-1,-2));
        gap(box,8);
        toggle=new Button(this);
        toggle.setAllCaps(false);
        toggle.setText("Play");
        toggle.setTextSize(19);
        toggle.setTypeface(MEDIUM);
        toggle.setTextColor(INK);
        toggle.setGravity(Gravity.CENTER);
        toggle.setPadding(dp(18),dp(10),dp(18),dp(10));
        toggle.setCompoundDrawablePadding(dp(9));
        toggle.setMinimumHeight(dp(64));
        toggle.setMinHeight(dp(64));
        toggle.setMinWidth(dp(126));
        toggle.setBackground(transportBackground(true));
        toggle.setCompoundDrawablesRelative(glyph(R.drawable.ic_play,20,INK),null,null,null);
        box.addView(toggle,new LinearLayout.LayoutParams(-2,-2));
        toggle.setOnClickListener(v->{
            if(state==PlaybackService.State.STARTING||state==PlaybackService.State.PLAYING||
                    state==PlaybackService.State.SWITCH_FAILED||state==PlaybackService.State.FOCUS_PAUSED||PlaybackService.active){
                startService(new Intent(this,PlaybackService.class).setAction(PlaybackService.STOP));
            }else{
                try{startForegroundService(new Intent(this,PlaybackService.class).setAction(PlaybackService.PLAY));}
                catch(RuntimeException ex){listener.changed(PlaybackService.State.ERROR,0);}
            }
        });
        gap(box,6);
        LinearLayout status=horizontal();status.setGravity(Gravity.CENTER);
        statusLight=new View(this);
        statusLight.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        status.addView(statusLight,new LinearLayout.LayoutParams(dp(7),dp(7)));
        stateText=text("Ready",13,MUTED,MEDIUM);
        stateText.setPadding(dp(7),0,0,0);
        stateText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.addView(stateText,new LinearLayout.LayoutParams(-2,-2));
        box.addView(status,new LinearLayout.LayoutParams(-1,-2));
        timerText=text("",12,ACCENT,NUMERIC);
        timerText.setGravity(Gravity.CENTER);
        timerText.setPadding(0,dp(3),0,0);
        timerText.setVisibility(View.GONE);
        box.addView(timerText,new LinearLayout.LayoutParams(-1,-2));
    }

    private void sounds(LinearLayout parent){
        LinearLayout box=card(parent,false);
        box.addView(section("SOUND LIBRARY"));
        gap(box,7);
        // Full-width rows at larger text sizes prevent orphan letters or
        // reducing the user's font setting to fit three columns.
        boolean stacked=getResources().getConfiguration().fontScale>1.25f;
        LinearLayout row=stacked?vertical():horizontal();
        categoryTile(row,SoundLibrary.Category.TRAIN,R.drawable.ic_train,false,stacked);
        categoryTile(row,SoundLibrary.Category.AIRCRAFT,R.drawable.ic_aircraft,false,stacked);
        categoryTile(row,SoundLibrary.Category.NOISE,R.drawable.ic_white,true,stacked);
        box.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private void categoryTile(LinearLayout row,SoundLibrary.Category category,int icon,boolean last,boolean stacked){
        Button tile=new Button(this);
        tile.setText(category.title);
        tile.setContentDescription("Browse "+category.title+" sounds");
        tile.setTextColor(INK);tile.setTextSize(14);tile.setAllCaps(false);
        tile.setTypeface(MEDIUM);tile.setGravity(stacked?Gravity.START|Gravity.CENTER_VERTICAL:Gravity.CENTER);
        tile.setSingleLine(false);tile.setCompoundDrawablePadding(dp(stacked?10:5));
        tile.setPadding(dp(stacked?12:5),dp(8),dp(stacked?12:5),dp(8));
        tile.setMinimumHeight(dp(stacked?56:70));tile.setMinHeight(dp(stacked?56:70));tile.setMinWidth(0);
        tile.setBackground(choiceBackground());
        if(stacked)tile.setCompoundDrawablesRelative(glyph(icon,26,MUTED),null,null,null);
        else tile.setCompoundDrawablesRelative(null,glyph(icon,26,MUTED),null,null);
        LinearLayout.LayoutParams params=stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1);
        if(!last){if(stacked)params.bottomMargin=dp(6);else params.setMarginEnd(dp(6));}
        row.addView(tile,params);
        categoryButtons.put(category,tile);
        tile.setOnClickListener(v->showLibrary(category));
    }
    private void showLibrary(SoundLibrary.Category category){
        // Native dialog owns focus, Back, dismissal and accessibility traversal.
        // Actual catalog entries only; no fabricated future choices.
        ScrollView scroll=new ScrollView(this);
        LinearLayout list=vertical();list.setPadding(dp(12),dp(4),dp(12),dp(6));
        scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
        AlertDialog dialog=new AlertDialog.Builder(this)
                .setTitle(category.title+" sounds").setView(scroll)
                .setNegativeButton("Close",null).create();
        for(SoundLibrary.Entry entry:SoundLibrary.in(category)){
            RadioButton item=new RadioButton(this);
            item.setId(View.generateViewId());
            String label=entry.title(),detail=entry.detail;
            SpannableString styled=new SpannableString(label+"\n"+detail);
            styled.setSpan(new RelativeSizeSpan(.78f),label.length()+1,styled.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(MUTED),label.length()+1,styled.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            item.setText(styled);item.setContentDescription(label+", "+detail);
            item.setTextSize(17);item.setTextColor(INK);item.setTypeface(MEDIUM);
            item.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{ACCENT,MUTED}));
            item.setMinHeight(dp(56));item.setMinimumHeight(dp(56));
            item.setPadding(dp(8),dp(6),dp(8),dp(6));
            item.setChecked(prefs.sound()==entry.sound);
            item.setBackground(choiceBackground());
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.bottomMargin=dp(6);list.addView(item,lp);
            item.setOnClickListener(v->{chooseSound(entry.sound);dialog.dismiss();});
        }
        dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().setBackgroundDrawable(round(PANEL,18,BORDER));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(ACCENT);
    }
    private void chooseSound(Ambience.Sound sound){
        if(SoundLibrary.find(sound)==null)return;
        if(prefs.sound()!=sound){prefs.setSound(sound);refresh(false);}
        updateSelection(prefs.sound());
    }
    private void updateSelection(Ambience.Sound sound){
        SoundLibrary.Entry selected=SoundLibrary.find(sound);
        for(SoundLibrary.Category category:SoundLibrary.Category.values()){
            Button view=categoryButtons.get(category);
            if(view!=null){
                boolean active=selected!=null&&selected.category==category;
                view.setSelected(active);
                view.setTypeface(active?Typeface.DEFAULT_BOLD:MEDIUM);
                Drawable[] icons=view.getCompoundDrawablesRelative();
                for(Drawable icon:icons)if(icon!=null)icon.setTint(active?ACCENT:MUTED);
            }
        }
        if(selectedSound!=null)selectedSound.setText(sound.label);
        updateFavorite();
    }
    private void pinCurrent(){
        Ambience.Sound current=prefs.sound(),favorite=prefs.favorite();
        if(SoundLibrary.find(current)==null)return;
        if(!prefs.setFavorite(current==favorite?null:current)){
            Toast.makeText(this,"Could not save favorite. Try again.",Toast.LENGTH_SHORT).show();return;
        }
        updateFavorite();
    }
    private void updateFavorite(){
        if(favoritePin==null||favoriteShortcut==null)return;
        Ambience.Sound favorite=prefs.favorite(),current=prefs.sound();
        boolean pinned=current==favorite;
        favoritePin.setSelected(pinned);
        favoritePin.setContentDescription(pinned?"Remove current favorite":
                favorite==null?"Pin current sound as favorite":"Replace favorite with current sound");
        favoritePin.setCompoundDrawablesRelative(glyph(pinned?R.drawable.ic_star_filled:R.drawable.ic_star_outline,24,pinned?ACCENT:MUTED),null,null,null);
        favoriteShortcut.setVisibility(favorite==null?View.GONE:View.VISIBLE);
        if(favorite!=null){
            favoriteShortcut.setText("Favorite · "+favorite.label);
            favoriteShortcut.setContentDescription("Select favorite: "+favorite.label);
            favoriteShortcut.setSelected(pinned);
        }
    }
    private void mix(LinearLayout parent){
        LinearLayout box=card(parent,false);
        box.addView(section("SOUND LEVELS"));
        slider(box,"Volume",100,prefs.volume(),false);
        slider(box,"Bass",40,prefs.bass(),true);
    }
    private void slider(LinearLayout parent,String name,int max,int progress,boolean bass){
        LinearLayout heading=horizontal();heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=text(name,14,INK,MEDIUM);
        heading.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView value=text(level(progress,bass),13,INK,NUMERIC);
        value.setGravity(Gravity.END);
        heading.addView(value,new LinearLayout.LayoutParams(-2,-2));
        parent.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        SeekBar bar=new SeekBar(this);
        bar.setMax(max);bar.setProgress(progress);
        bar.setContentDescription(name);
        bar.setMinimumHeight(dp(48));
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(TRACK));
        bar.setThumbTintList(ColorStateList.valueOf(INK));
        bar.setSplitTrack(false);
        bar.setPadding(dp(8),0,dp(8),0);
        // Native SeekBar's default measured height can be smaller than its suggested minimum.
        parent.addView(bar,new LinearLayout.LayoutParams(-1,dp(48)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){
                if(!user)return;
                if(bass)prefs.setBass(n);else prefs.setVolume(n);
                value.setText(level(n,bass));refresh(false);
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
    }
    private String level(int p,boolean bass){return bass?String.format(Locale.ROOT,"+%.1f dB",p/10.0):p+"%";}

    private void timer(LinearLayout parent){
        LinearLayout box=card(parent,false);
        box.addView(section("SLEEP TIMER"));
        Spinner duration=new Spinner(this);
        String[] labels={"Off","15 minutes","30 minutes","60 minutes","120 minutes"};
        int[] minutes={0,15,30,60,120};
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,labels){
            @Override public View getView(int position,View convertView,ViewGroup group){
                TextView view=text(getItem(position),15,INK,MEDIUM);view.setMinHeight(dp(48));view.setGravity(Gravity.CENTER_VERTICAL);return view;
            }
            @Override public View getDropDownView(int position,View convertView,ViewGroup group){
                TextView view=text(getItem(position),15,INK,MEDIUM);view.setMinHeight(dp(48));
                view.setPadding(dp(14),dp(8),dp(14),dp(8));view.setGravity(Gravity.CENTER_VERTICAL);return view;
            }
        };
        duration.setAdapter(adapter);duration.setMinimumHeight(dp(48));duration.setContentDescription("Sleep timer");
        duration.setPopupBackgroundDrawable(round(PANEL,12,BORDER));
        duration.setBackgroundTintList(ColorStateList.valueOf(MUTED));
        for(int i=0;i<minutes.length;i++)if(minutes[i]==prefs.minutes())duration.setSelection(i,false);
        duration.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int position,long id){
                if(prefs.minutes()!=minutes[position]){prefs.setMinutes(minutes[position]);refresh(true);}
            }
            public void onNothingSelected(AdapterView<?> p){}
        });
        box.addView(duration,new LinearLayout.LayoutParams(-1,dp(48)));
    }

    private void interruptions(LinearLayout parent){
        LinearLayout box=card(parent,false);
        box.addView(section("INTERRUPTIONS"));
        Switch duck=new Switch(this);
        duck.setText("Lower volume when Android permits");
        duck.setTextColor(INK);duck.setTextSize(14);duck.setChecked(prefs.duck());duck.setMinimumHeight(dp(48));
        duck.setOnCheckedChangeListener((v,checked)->prefs.setDuck(checked));
        box.addView(duck,new LinearLayout.LayoutParams(-1,-2));
        box.addView(text("Default: pause for other audio. Changes apply on your next play session. Headphone disconnect stops sound.",12,MUTED,Typeface.DEFAULT));
    }

    private LinearLayout vertical(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);return v;}
    private LinearLayout card(LinearLayout parent,boolean metal){
        LinearLayout box=vertical();
        box.setBackground(metal?gradient(PANEL_TOP,PANEL,18,BORDER,1):round(PANEL,15,BORDER));
        box.setPadding(dp(12),dp(11),dp(12),dp(11));
        parent.addView(box,new LinearLayout.LayoutParams(-1,-2));return box;
    }
    private TextView section(String title){TextView label=text(title,11,MUTED,MEDIUM);label.setLetterSpacing(.10f);return label;}
    private TextView text(String s,int size,int color,Typeface font){
        TextView v=new TextView(this);v.setText(s);v.setTextColor(color);v.setTextSize(size);v.setTypeface(font);return v;
    }
    private void gap(LinearLayout x,int height){x.addView(new View(this),new LinearLayout.LayoutParams(1,dp(height)));}
    private GradientDrawable round(int color,int radius,int border){return gradient(color,color,radius,border,border==0?0:1);}
    private GradientDrawable gradient(int top,int bottom,int radius,int border,int stroke){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom});
        d.setCornerRadius(dp(radius));if(stroke>0)d.setStroke(dp(stroke),border);return d;
    }
    private Drawable transportBackground(boolean ready){
        GradientDrawable base=ready?gradient(CRIMSON,CRIMSON_DARK,34,ACCENT,1):
                gradient(PANEL_TOP,BACKGROUND,34,ACCENT,2);
        return new RippleDrawable(ColorStateList.valueOf(0x33ffffff),base,null);
    }
    private Drawable favoriteBackground(){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},gradient(PANEL_TOP,PANEL,12,INK,2));
        states.addState(new int[]{},gradient(PANEL_TOP,BACKGROUND,12,CONTROL_BORDER,1));
        return new RippleDrawable(ColorStateList.valueOf(0x26ffffff),states,null);
    }
    private Drawable choiceBackground(){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected,android.R.attr.state_focused},gradient(PANEL_TOP,PANEL,12,INK,2));
        states.addState(new int[]{android.R.attr.state_selected},gradient(0xff312226,PANEL,12,ACCENT,2));
        states.addState(new int[]{android.R.attr.state_checked,android.R.attr.state_focused},gradient(PANEL_TOP,PANEL,12,INK,2));
        states.addState(new int[]{android.R.attr.state_checked},gradient(0xff312226,PANEL,12,ACCENT,2));
        states.addState(new int[]{android.R.attr.state_focused},gradient(PANEL_TOP,PANEL,12,INK,2));
        states.addState(new int[]{},gradient(PANEL_TOP,BACKGROUND,12,CONTROL_BORDER,1));
        return new RippleDrawable(ColorStateList.valueOf(0x26ffffff),states,null);
    }
    private Drawable glyph(int id,int size,int color){
        Drawable drawable=getDrawable(id);
        if(drawable!=null){drawable=drawable.mutate();drawable.setTint(color);drawable.setBounds(0,0,dp(size),dp(size));}
        return drawable;
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void refresh(boolean timer){if(playback!=null)playback.refreshSettings(timer);}
    @Override protected void onStart(){super.onStart();bound=bindService(new Intent(this,PlaybackService.class),connection,BIND_AUTO_CREATE);}
    @Override protected void onStop(){if(playback!=null)playback.unsubscribe(listener);if(bound)unbindService(connection);bound=false;playback=null;super.onStop();}
}
