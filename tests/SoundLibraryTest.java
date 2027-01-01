package io.github.tbols2721.ambientsounds;

import java.util.HashSet;
import java.util.Set;

public final class SoundLibraryTest {
    public static void main(String[] args){
        Set<String> ids=new HashSet<>();
        for(SoundLibrary.Category c:SoundLibrary.Category.values()){
            for(SoundLibrary.Entry e:SoundLibrary.in(c)){
                if(e.category!=c||!ids.add(e.id())||SoundLibrary.byId(e.id())!=e.sound||
                        SoundLibrary.find(e.sound)!=e||!e.title().equals(e.sound.label)){
                    throw new AssertionError("Invalid stable catalog entry");
                }
            }
        }
        for(Ambience.Sound s:Ambience.Sound.values())if(!ids.contains(s.name()))throw new AssertionError("Missing available sound: "+s);
        if(SoundLibrary.byId(null)!=null||SoundLibrary.byId("missing")!=null||
                SoundLibrary.byId("aircraft")!=null||SoundLibrary.find(null)!=null)throw new AssertionError("Invalid favorite ID accepted");
        if(SoundLibrary.byId("AIRCRAFT")!=Ambience.Sound.AIRCRAFT||SoundLibrary.byId("TRAIN")!=Ambience.Sound.TRAIN)
            throw new AssertionError("Existing stable transport IDs changed");
        System.out.println("Catalog IDs, categories, complete available selection and missing favorite fallback passed");
    }
}
