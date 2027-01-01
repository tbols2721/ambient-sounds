package io.github.tbols2721.ambientsounds;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Collections;

/** Read packaged public change notes only. Does not read app data or use the network. */
final class Changelog {
    record Release(String version, String date, List<String> changes) {}

    static List<Release> load(Context context) throws Exception {
        try(InputStream input=context.getAssets().open("changelog.json")) {
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            byte[] chunk=new byte[4096];
            int count;
            while((count=input.read(chunk))!=-1) {
                if(output.size()+count>65536)throw new IllegalArgumentException("Changelog size");
                output.write(chunk,0,count);
            }
            JSONObject catalog=new JSONObject(output.toString(StandardCharsets.UTF_8.name()));
            if(catalog.getInt("schema")!=1)throw new IllegalArgumentException("Changelog schema");
            JSONArray releases=catalog.getJSONArray("releases");
            if(releases.length()<1 || releases.length()>100)throw new IllegalArgumentException("Changelog count");
            List<Release> result=new ArrayList<>();
            HashSet<String> versions=new HashSet<>();
            String installed=context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName;
            for(int i=0;i<releases.length();i++){
                JSONObject row=releases.getJSONObject(i);
                String version=row.getString("version");
                String date=row.getString("date");
                if(!versions.add(version) || (i==0 && !version.equals(installed)) ||
                    !version.matches("[0-9]+\\.[0-9]+\\.[0-9]+") || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
                    throw new IllegalArgumentException("Changelog version");
                JSONArray changes=row.getJSONArray("changes");
                if(changes.length()<1 || changes.length()>40)throw new IllegalArgumentException("Changelog changes");
                List<String> filtered=new ArrayList<>();
                for(int j=0;j<changes.length();j++){
                    JSONObject item=changes.getJSONObject(j);
                    JSONArray platforms=item.getJSONArray("platforms");
                    boolean android=false;
                    for(int k=0;k<platforms.length();k++)if("android".equals(platforms.getString(k)))android=true;
                    if(android)filtered.add(item.getString("kind")+" · "+item.getString("text"));
                }
                if(!filtered.isEmpty())result.add(new Release(version,date,Collections.unmodifiableList(filtered)));
            }
            return Collections.unmodifiableList(result);
        }
    }

}
