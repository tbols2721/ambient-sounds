package io.github.tbols2721.ambientsounds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Explicit catalog of the available sounds. Stable IDs are the existing Sound enum names. */
final class SoundLibrary {
    enum Category {
        TRAIN("Train"), AIRCRAFT("Aircraft"), NOISE("Noise");
        final String title;
        Category(String title){this.title=title;}
    }
    static final class Entry {
        final Ambience.Sound sound;
        final Category category;
        final String detail;
        Entry(Ambience.Sound sound,Category category,String detail){this.sound=sound;this.category=category;this.detail=detail;}
        String id(){return sound.name();}
        String title(){return sound.label;}
    }
    private static final Entry[] ENTRIES={
            new Entry(Ambience.Sound.TRAIN,Category.TRAIN,"Generated · continuous"),
            new Entry(Ambience.Sound.TRAIN_SMOOTH,Category.TRAIN,"Generated · continuous"),
            new Entry(Ambience.Sound.AIRCRAFT,Category.AIRCRAFT,"Recorded · 3m 30s loop"),
            new Entry(Ambience.Sound.AIRCRAFT_A320,Category.AIRCRAFT,"Recorded · 4m loop"),
            new Entry(Ambience.Sound.WHITE,Category.NOISE,"Generated · continuous"),
            new Entry(Ambience.Sound.PINK,Category.NOISE,"Generated · continuous"),
            new Entry(Ambience.Sound.BROWN,Category.NOISE,"Generated · continuous")
    };
    private SoundLibrary(){}
    static Entry find(Ambience.Sound sound){
        for(Entry entry:ENTRIES)if(entry.sound==sound)return entry;
        return null;
    }
    static Ambience.Sound byId(String id){
        if(id==null)return null;
        for(Entry entry:ENTRIES)if(entry.id().equals(id))return entry.sound;
        return null;
    }
    static List<Entry> in(Category category){
        List<Entry> items=new ArrayList<>();
        for(Entry entry:ENTRIES)if(entry.category==category)items.add(entry);
        return Collections.unmodifiableList(items);
    }
}
