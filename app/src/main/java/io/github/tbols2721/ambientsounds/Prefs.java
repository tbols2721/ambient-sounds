package io.github.tbols2721.ambientsounds;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    final SharedPreferences store;
    Prefs(Context c) { store = c.getSharedPreferences("ambient-preferences", Context.MODE_PRIVATE); }
    Ambience.Sound sound() { return Ambience.Sound.parse(store.getString("sound", "AIRCRAFT")); }
    Ambience.Sound favorite(){try{return SoundLibrary.byId(store.getString("favorite_sound",null));}catch(ClassCastException invalid){return null;}}
    boolean setFavorite(Ambience.Sound sound){
        SharedPreferences.Editor edit=store.edit();
        if(sound==null)edit.remove("favorite_sound");
        else if(SoundLibrary.find(sound)!=null)edit.putString("favorite_sound",sound.name());
        else return false;
        // Explicit pin action: acknowledge only after the small local preference commits.
        return edit.commit();
    }
    int volume() { return Math.max(0, Math.min(100, store.getInt("volume",25))); }
    int bass() { return Math.max(0, Math.min(40, store.getInt("bass",15))); }
    int minutes() {
        int n=store.getInt("minutes",0);
        return n==15||n==30||n==60||n==120?n:0;
    }
    boolean duck() { return store.getBoolean("duck",false); }
    void setSound(Ambience.Sound s) { store.edit().putString("sound",s.name()).apply(); }
    void setVolume(int v) { store.edit().putInt("volume",Math.max(0,Math.min(v,100))).apply(); }
    void setBass(int b) { store.edit().putInt("bass",Math.max(0,Math.min(b,40))).apply(); }
    void setMinutes(int m) { if(m==0||m==15||m==30||m==60||m==120) store.edit().putInt("minutes",m).apply(); }
    void setDuck(boolean d) { store.edit().putBoolean("duck",d).apply(); }
}
