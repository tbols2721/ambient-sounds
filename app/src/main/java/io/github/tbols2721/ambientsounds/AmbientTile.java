package io.github.tbols2721.ambientsounds;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** User-added tile stops an active session or opens the app for a cold start. */
public final class AmbientTile extends TileService {
    @Override public void onStartListening(){super.onStartListening();refresh();}
    private void refresh(){
        Tile tile=getQsTile();if(tile==null)return;
        tile.setState(PlaybackService.active?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        tile.setLabel("Ambient Sounds");tile.updateTile();
    }
    @Override public void onClick(){
        super.onClick();
        if(PlaybackService.active){
            startService(new Intent(this,PlaybackService.class).setAction(PlaybackService.STOP));
            refresh();
            return;
        }
        Intent i=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if(Build.VERSION.SDK_INT>=34) startActivityAndCollapse(PendingIntent.getActivity(this,3,i,PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }
}
