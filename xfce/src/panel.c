/* Ambient Sounds external Xfce panel plugin. Original project code. */
#include <libxfce4panel/libxfce4panel.h>
#include <gtk/gtk.h>
#include <gio/gio.h>
#include <glib/gstdio.h>
#include <sys/stat.h>
#include <unistd.h>
#include <signal.h>
#include <errno.h>
#include <string.h>

#define JAR "/usr/lib/ambient-sounds-xfce/player.jar"
static const char *ids[]={"AIRCRAFT","AIRCRAFT_A320","TRAIN","TRAIN_SMOOTH","WHITE","PINK","BROWN"};
static const char *labels[]={"737 cabin","A320 cabin","Deep rail","Smooth rail","White noise","Pink noise","Brown noise"};
#define COUNT 7
typedef struct State State;
struct State {
    gint refs;
    XfcePanelPlugin *plugin;
    GtkWidget *play,*icon,*status,*popover,*menu,*choose,*favorite,*play_favorite,*volume,*bass;
    GSubprocess *child;
    GDataInputStream *messages;
    GCancellable *read_cancel;
    guint timeout, level_timer, startup_timer;
    int selected, pinned, vol, db10, pending;
    gboolean disposed, stopping, playing, failed, updating, autohide_blocked;
};
static State *ref_state(State *s){s->refs++;return s;}
static void unref_state(State *s){if(--s->refs==0)g_free(s);}
static int by_id(const char *text){if(text)for(int i=0;i<COUNT;i++)if(!strcmp(text,ids[i]))return i;return -1;}
static const char *state_text(State *s){
    if(s->failed)return "Output unavailable";
    if(s->stopping)return "Stopping";
    if(s->playing)return "Playing";
    if(s->child)return "Preparing";
    return "Ready";
}
static void accessible(GtkWidget *w,const char *name){
    AtkObject *a=gtk_widget_get_accessible(w);if(a)atk_object_set_name(a,name);
}
static void update(State *s){
    if(s->disposed)return;
    const char *state=state_text(s);
    gtk_image_set_from_icon_name(GTK_IMAGE(s->icon),s->child?"media-playback-stop-symbolic":"media-playback-start-symbolic",GTK_ICON_SIZE_BUTTON);
    char *detail=g_strdup_printf("%s · %s",state,labels[s->selected]);
    gtk_label_set_text(GTK_LABEL(s->status),detail);
    gtk_widget_set_tooltip_text(s->play,detail);
    accessible(s->play,s->child?"Stop ambient sound":"Play selected ambient sound");
    g_free(detail);
    gtk_button_set_label(GTK_BUTTON(s->favorite),s->pinned==s->selected?"Remove favorite":"Pin selected as favorite");
    gtk_widget_set_sensitive(s->favorite,!s->stopping);
    gtk_widget_set_sensitive(s->play_favorite,s->pinned>=0&&!s->stopping);
    gtk_widget_set_sensitive(s->play,!s->stopping);
}
static void save(State *s){
    if(s->disposed)return;
    gchar *path=xfce_panel_plugin_save_location(s->plugin,TRUE);
    if(!path)return;
    GKeyFile *k=g_key_file_new();
    g_key_file_set_string(k,"Ambient","sound",ids[s->selected]);
    g_key_file_set_string(k,"Ambient","favorite",s->pinned<0?"":ids[s->pinned]);
    g_key_file_set_integer(k,"Ambient","volume",s->vol);
    g_key_file_set_integer(k,"Ambient","bass_tenths",s->db10);
    gsize len=0;gchar *data=g_key_file_to_data(k,&len,NULL);
    if(data){g_file_set_contents(path,data,len,NULL);g_free(data);}
    g_key_file_unref(k);g_free(path);
}
static void load(State *s){
    s->selected=0;s->pinned=-1;s->vol=35;s->db10=0;s->pending=-1;
    gchar *path=xfce_panel_plugin_lookup_rc_file(s->plugin);
    if(!path)return;
    struct stat st;
    if(g_lstat(path,&st)==0 && S_ISREG(st.st_mode) && st.st_size>=0 && st.st_size<=4096){
        GKeyFile *k=g_key_file_new();
        if(g_key_file_load_from_file(k,path,G_KEY_FILE_NONE,NULL)){
            gchar *sound=g_key_file_get_string(k,"Ambient","sound",NULL);
            gchar *favorite=g_key_file_get_string(k,"Ambient","favorite",NULL);
            int i=by_id(sound);if(i>=0)s->selected=i;
            s->pinned=by_id(favorite);g_free(sound);g_free(favorite);
            GError *e=NULL;int v=g_key_file_get_integer(k,"Ambient","volume",&e);
            if(!e&&v>=0&&v<=100)s->vol=v;
            g_clear_error(&e);int b=g_key_file_get_integer(k,"Ambient","bass_tenths",&e);
            if(!e&&b>=0&&b<=40)s->db10=b;
            g_clear_error(&e);
        }
        g_key_file_unref(k);
    }
    g_free(path);
}
static gboolean send_command(State *s,const char *cmd){
    if(!s->child)return FALSE;
    GOutputStream *in=g_subprocess_get_stdin_pipe(s->child);
    // Commands are tiny and infrequent; nonblocking Unix pipe write avoids a hung child freezing the panel.
    if(!G_IS_POLLABLE_OUTPUT_STREAM(in))return FALSE;
    GError *err=NULL;gsize len=strlen(cmd);
    gssize n=g_pollable_output_stream_write_nonblocking(G_POLLABLE_OUTPUT_STREAM(in),cmd,len,NULL,&err);
    if(n!=(gssize)len)g_debug("Ambient Sounds: control pipe not writable");
    g_clear_error(&err);return n==(gssize)len;
}
static void start(State *s);
static void kill_group_if_owned(GSubprocess *child,int sig){
    const gchar *id=g_subprocess_get_identifier(child);
    if(!id)return;
    gchar *end=NULL;gint64 pid=g_ascii_strtoll(id,&end,10);
    if(!end||*end||pid<=1||pid>G_MAXINT)return;
    if(getpgid((pid_t)pid)==(pid_t)pid)kill(-(pid_t)pid,sig);
    else g_subprocess_send_signal(child,sig);
}
static gboolean timeout_stop(gpointer data){
    State *s=data;s->timeout=0;
    if(s->child){g_debug("Ambient Sounds: bounded stop deadline");s->failed=TRUE;kill_group_if_owned(s->child,SIGKILL);g_subprocess_force_exit(s->child);}
    return G_SOURCE_REMOVE;
}
static void stop(State *s,gboolean keep_pending){
    if(!keep_pending)s->pending=-1;
    if(!s->child||s->stopping)return;
    s->stopping=TRUE;s->playing=FALSE;
    if(s->startup_timer){g_source_remove(s->startup_timer);s->startup_timer=0;}
    if(!send_command(s,"STOP\n"))kill_group_if_owned(s->child,SIGTERM);
    if(!s->timeout)s->timeout=g_timeout_add_full(G_PRIORITY_DEFAULT,2000,timeout_stop,ref_state(s),(GDestroyNotify)unref_state);
    update(s);
}
static gboolean startup_timeout(gpointer data){
    State *s=data;s->startup_timer=0;
    if(s->child&&!s->playing){s->failed=TRUE;stop(s,FALSE);}
    return G_SOURCE_REMOVE;
}
static gboolean flush_levels(gpointer data){
    State *s=data;s->level_timer=0;
    if(!s->disposed)save(s);
    if(!s->disposed && s->child && !s->stopping){
        char line[32];
        g_snprintf(line,sizeof(line),"VOLUME %d\n",s->vol);
        gboolean ok=send_command(s,line);
        g_snprintf(line,sizeof(line),"BASS %d\n",s->db10);
        if(!ok||!send_command(s,line)){s->failed=TRUE;stop(s,FALSE);}
    }
    return G_SOURCE_REMOVE;
}
static void message_read(GObject *object,GAsyncResult *result,gpointer data){
    State *s=data;gsize length=0;GError *err=NULL;
    char *line=g_data_input_stream_read_line_finish(G_DATA_INPUT_STREAM(object),result,&length,&err);
    if(!s->disposed && s->messages==G_DATA_INPUT_STREAM(object) && line){
        if(length==7&&!strcmp(line,"PLAYING")&&!s->stopping){s->playing=TRUE;if(s->startup_timer){g_source_remove(s->startup_timer);s->startup_timer=0;}}
        else if(length==5&&!strcmp(line,"ERROR")){g_debug("Ambient Sounds: renderer reported unavailable output");s->failed=TRUE;s->playing=FALSE;s->pending=-1;}
        else if(length==7&&!strcmp(line,"STOPPED")){s->playing=FALSE;}
        else if(strcmp(line,"PLAYING")){g_debug("Ambient Sounds: invalid renderer status");s->failed=TRUE;stop(s,FALSE);}
        update(s);
        g_data_input_stream_read_line_async(s->messages,G_PRIORITY_DEFAULT,s->read_cancel,message_read,ref_state(s));
    }
    g_free(line);g_clear_error(&err);unref_state(s);
}
static void child_done(GObject *object,GAsyncResult *result,gpointer data){
    State *s=data;GError *err=NULL;
    gboolean ok=g_subprocess_wait_finish(G_SUBPROCESS(object),result,&err);
    if(s->child==G_SUBPROCESS(object)){
        if(!ok||!g_subprocess_get_successful(s->child)){g_debug("Ambient Sounds: renderer exited unsuccessfully");s->failed=TRUE;}
        else g_debug("Ambient Sounds: renderer stopped successfully");
        if(s->timeout){g_source_remove(s->timeout);s->timeout=0;}
        if(s->startup_timer){g_source_remove(s->startup_timer);s->startup_timer=0;}
        if(s->read_cancel)g_cancellable_cancel(s->read_cancel);
        g_clear_object(&s->messages);g_clear_object(&s->read_cancel);g_clear_object(&s->child);
        s->playing=FALSE;s->stopping=FALSE;
        int next=s->pending;s->pending=-1;
        if(!s->disposed){
            if(next>=0&&!s->failed){s->selected=next;save(s);start(s);}
            s->updating=TRUE;gtk_combo_box_set_active(GTK_COMBO_BOX(s->choose),s->selected);s->updating=FALSE;
            update(s);
        }
    }
    g_clear_error(&err);unref_state(s);
}
static void child_setup(gpointer ignored){(void)ignored;setpgid(0,0);}
static void start(State *s){
    if(s->disposed||s->child)return;
    s->failed=FALSE;s->playing=FALSE;s->stopping=FALSE;
    char volume[8],bass[8],uid[24];g_snprintf(volume,sizeof(volume),"%d",s->vol);g_snprintf(bass,sizeof(bass),"%d",s->db10);
    g_snprintf(uid,sizeof(uid),"%lu",(unsigned long)getuid());
    const gchar *argv[]={"/usr/bin/java","-Xms16m","-Xmx128m","-cp",JAR,
        "io.github.tbols2721.ambientsounds.DesktopPlayer",ids[s->selected],volume,bass,uid,NULL};
    GSubprocessLauncher *launch=g_subprocess_launcher_new(G_SUBPROCESS_FLAGS_STDIN_PIPE|G_SUBPROCESS_FLAGS_STDOUT_PIPE|G_SUBPROCESS_FLAGS_STDERR_SILENCE);
    g_subprocess_launcher_set_child_setup(launch,child_setup,NULL,NULL);
    const char *vars[]={"JAVA_TOOL_OPTIONS","_JAVA_OPTIONS","JDK_JAVA_OPTIONS","CLASSPATH","PULSE_SERVER","PULSE_SINK","PULSE_SOURCE","FFREPORT",NULL};
    for(int i=0;vars[i];i++)g_subprocess_launcher_unsetenv(launch,vars[i]);
    GError *err=NULL;s->child=g_subprocess_launcher_spawnv(launch,argv,&err);g_object_unref(launch);
    if(!s->child){s->failed=TRUE;g_clear_error(&err);update(s);return;}
    s->read_cancel=g_cancellable_new();
    s->messages=g_data_input_stream_new(g_subprocess_get_stdout_pipe(s->child));
    g_data_input_stream_read_line_async(s->messages,G_PRIORITY_DEFAULT,s->read_cancel,message_read,ref_state(s));
    g_subprocess_wait_async(s->child,NULL,child_done,ref_state(s));
    s->startup_timer=g_timeout_add_full(G_PRIORITY_DEFAULT,40000,startup_timeout,ref_state(s),(GDestroyNotify)unref_state);update(s);
}
static void choose_sound(State *s,int i,gboolean explicit_play){
    if(i<0||i>=COUNT||s->disposed)return;
    if(s->child){
        if(i!=s->selected||explicit_play){s->pending=i;stop(s,TRUE);}
    }else{s->selected=i;s->failed=FALSE;save(s);if(explicit_play)start(s);}
    s->updating=TRUE;gtk_combo_box_set_active(GTK_COMBO_BOX(s->choose),i);s->updating=FALSE;
    update(s);
}
static void play_cb(GtkButton *button,State *s){(void)button;if(s->child)stop(s,FALSE);else start(s);}
static void choice_cb(GtkComboBox *box,State *s){if(!s->updating)choose_sound(s,gtk_combo_box_get_active(box),FALSE);}
static void favorite_cb(GtkButton *button,State *s){(void)button;s->pinned=s->pinned==s->selected?-1:s->selected;save(s);update(s);}
static void favorite_play_cb(GtkButton *button,State *s){(void)button;if(s->pinned>=0)choose_sound(s,s->pinned,TRUE);}
static void level_cb(GtkRange *range,State *s){
    if(GTK_WIDGET(range)==s->volume)s->vol=(int)gtk_range_get_value(range);
    else s->db10=(int)(gtk_range_get_value(range)*10.0+0.5);
    if(!s->level_timer)s->level_timer=g_timeout_add_full(G_PRIORITY_DEFAULT,80,flush_levels,ref_state(s),(GDestroyNotify)unref_state);
}
static void window_hide(State *s){
    if(gtk_widget_get_visible(s->popover))gtk_widget_hide(s->popover);
    if(s->autohide_blocked){xfce_panel_plugin_block_autohide(s->plugin,FALSE);s->autohide_blocked=FALSE;}
}
static gboolean window_delete(GtkWidget *w,GdkEvent *event,State *s){
    (void)w;(void)event;window_hide(s);return TRUE;
}
static gboolean window_key(GtkWidget *w,GdkEventKey *event,State *s){
    (void)w;if(event->keyval==GDK_KEY_Escape){window_hide(s);xfce_panel_plugin_focus_widget(s->plugin,s->menu);return TRUE;}return FALSE;
}
static void close_cb(GtkButton *b,State *s){(void)b;window_hide(s);xfce_panel_plugin_focus_widget(s->plugin,s->menu);}
static void menu_cb(GtkButton *b,State *s){
    (void)b;
    if(gtk_widget_get_visible(s->popover)){window_hide(s);return;}
    xfce_panel_plugin_block_autohide(s->plugin,TRUE);s->autohide_blocked=TRUE;
    gtk_widget_show(s->popover);
    gint x=0,y=0;xfce_panel_plugin_position_widget(s->plugin,s->popover,s->menu,&x,&y);
    gtk_window_move(GTK_WINDOW(s->popover),x,y);
    gtk_window_present(GTK_WINDOW(s->popover));
    gtk_widget_grab_focus(s->choose);
}
static void free_data(XfcePanelPlugin *plugin,State *s){
    (void)plugin;save(s);window_hide(s);s->disposed=TRUE;s->pending=-1;
    if(s->level_timer){g_source_remove(s->level_timer);s->level_timer=0;}
    if(s->timeout){g_source_remove(s->timeout);s->timeout=0;}
    if(s->startup_timer){g_source_remove(s->startup_timer);s->startup_timer=0;}
    if(s->read_cancel)g_cancellable_cancel(s->read_cancel);
    if(s->child){
        // Plugin is about to disappear. Stop every process in the dedicated child group.
        kill_group_if_owned(s->child,SIGTERM);
    }
    unref_state(s);
}
static gboolean size_changed(XfcePanelPlugin *plugin,gint size,State *s){
    (void)plugin;gtk_widget_set_size_request(s->play,MAX(24,size-4),MAX(24,size-4));return TRUE;
}
static void orientation_changed(XfcePanelPlugin *plugin,GtkOrientation orientation,GtkWidget *box){
    (void)plugin;gtk_orientable_set_orientation(GTK_ORIENTABLE(box),orientation);
}
static void construct(XfcePanelPlugin *plugin){
    State *s=g_new0(State,1);s->refs=1;s->plugin=plugin;load(s);
    GtkWidget *box=gtk_box_new(xfce_panel_plugin_get_orientation(plugin),0);
    s->play=gtk_button_new();s->icon=gtk_image_new_from_icon_name("media-playback-start-symbolic",GTK_ICON_SIZE_BUTTON);
    gtk_container_add(GTK_CONTAINER(s->play),s->icon);gtk_button_set_relief(GTK_BUTTON(s->play),GTK_RELIEF_NONE);
    gtk_box_pack_start(GTK_BOX(box),s->play,TRUE,TRUE,0);
    GtkWidget *menu=gtk_button_new(),*arrow=gtk_image_new_from_icon_name("pan-down-symbolic",GTK_ICON_SIZE_MENU);s->menu=menu;
    gtk_button_set_image(GTK_BUTTON(menu),arrow);gtk_button_set_relief(GTK_BUTTON(menu),GTK_RELIEF_NONE);
    accessible(menu,"Ambient Sounds settings");gtk_widget_set_tooltip_text(menu,"Ambient Sounds settings");
    gtk_box_pack_start(GTK_BOX(box),menu,FALSE,FALSE,0);
    // A GtkPopover is clipped inside an external plugin's embedded X11 window.
    // Use the panel's supported position API for a compact separate GtkWindow,
    // compatible with Xfce 4.18 as well as 4.20.
    s->popover=gtk_window_new(GTK_WINDOW_TOPLEVEL);
    gtk_window_set_title(GTK_WINDOW(s->popover),"Ambient Sounds settings");
    gtk_window_set_decorated(GTK_WINDOW(s->popover),FALSE);
    gtk_window_set_resizable(GTK_WINDOW(s->popover),FALSE);
    gtk_window_set_skip_taskbar_hint(GTK_WINDOW(s->popover),TRUE);
    gtk_window_set_skip_pager_hint(GTK_WINDOW(s->popover),TRUE);
    gtk_window_set_keep_above(GTK_WINDOW(s->popover),TRUE);
    gtk_window_set_type_hint(GTK_WINDOW(s->popover),GDK_WINDOW_TYPE_HINT_DIALOG);
    xfce_panel_plugin_take_window(plugin,GTK_WINDOW(s->popover));
    GtkWidget *content=gtk_box_new(GTK_ORIENTATION_VERTICAL,8);
    gtk_container_set_border_width(GTK_CONTAINER(content),12);
    gtk_widget_set_size_request(content,245,-1);gtk_container_add(GTK_CONTAINER(s->popover),content);
    GtkWidget *title=gtk_label_new("Ambient Sounds");gtk_label_set_xalign(GTK_LABEL(title),0);
    gtk_box_pack_start(GTK_BOX(content),title,FALSE,FALSE,0);
    s->status=gtk_label_new(NULL);gtk_label_set_xalign(GTK_LABEL(s->status),0);gtk_box_pack_start(GTK_BOX(content),s->status,FALSE,FALSE,0);
    s->choose=gtk_combo_box_text_new();accessible(s->choose,"Choose ambient sound");
    for(int i=0;i<COUNT;i++)gtk_combo_box_text_append_text(GTK_COMBO_BOX_TEXT(s->choose),labels[i]);
    gtk_combo_box_set_active(GTK_COMBO_BOX(s->choose),s->selected);gtk_box_pack_start(GTK_BOX(content),s->choose,FALSE,FALSE,0);
    s->favorite=gtk_button_new_with_label("Pin selected as favorite");s->play_favorite=gtk_button_new_with_label("Play favorite");
    gtk_box_pack_start(GTK_BOX(content),s->favorite,FALSE,FALSE,0);gtk_box_pack_start(GTK_BOX(content),s->play_favorite,FALSE,FALSE,0);
    GtkWidget *volume_label=gtk_label_new("Volume");gtk_label_set_xalign(GTK_LABEL(volume_label),0);
    gtk_box_pack_start(GTK_BOX(content),volume_label,FALSE,FALSE,0);
    s->volume=gtk_scale_new_with_range(GTK_ORIENTATION_HORIZONTAL,0,100,1);accessible(s->volume,"Volume percent");
    gtk_range_set_value(GTK_RANGE(s->volume),s->vol);gtk_box_pack_start(GTK_BOX(content),s->volume,FALSE,FALSE,0);
    GtkWidget *bass_label=gtk_label_new("Bass boost (dB)");gtk_label_set_xalign(GTK_LABEL(bass_label),0);
    gtk_box_pack_start(GTK_BOX(content),bass_label,FALSE,FALSE,0);
    s->bass=gtk_scale_new_with_range(GTK_ORIENTATION_HORIZONTAL,0,4,0.1);accessible(s->bass,"Bass boost in decibels");
    gtk_scale_set_digits(GTK_SCALE(s->bass),1);gtk_range_set_value(GTK_RANGE(s->bass),s->db10/10.0);
    gtk_box_pack_start(GTK_BOX(content),s->bass,FALSE,FALSE,0);
    GtkWidget *note=gtk_label_new("Offline · Keep output comfortable.");
    gtk_label_set_xalign(GTK_LABEL(note),0);gtk_box_pack_start(GTK_BOX(content),note,FALSE,FALSE,0);
    GtkWidget *close=gtk_button_new_with_label("Close settings");gtk_box_pack_start(GTK_BOX(content),close,FALSE,FALSE,0);
    g_signal_connect(close,"clicked",G_CALLBACK(close_cb),s);
    g_signal_connect(menu,"clicked",G_CALLBACK(menu_cb),s);
    g_signal_connect(s->popover,"delete-event",G_CALLBACK(window_delete),s);
    g_signal_connect(s->popover,"key-press-event",G_CALLBACK(window_key),s);
    g_signal_connect(s->play,"clicked",G_CALLBACK(play_cb),s);
    g_signal_connect(s->choose,"changed",G_CALLBACK(choice_cb),s);
    g_signal_connect(s->favorite,"clicked",G_CALLBACK(favorite_cb),s);
    g_signal_connect(s->play_favorite,"clicked",G_CALLBACK(favorite_play_cb),s);
    g_signal_connect(s->volume,"value-changed",G_CALLBACK(level_cb),s);
    g_signal_connect(s->bass,"value-changed",G_CALLBACK(level_cb),s);
    g_signal_connect(plugin,"free-data",G_CALLBACK(free_data),s);
    g_signal_connect(plugin,"size-changed",G_CALLBACK(size_changed),s);
    g_signal_connect(plugin,"orientation-changed",G_CALLBACK(orientation_changed),box);
    xfce_panel_plugin_add_action_widget(plugin,s->play);xfce_panel_plugin_add_action_widget(plugin,menu);
    gtk_container_add(GTK_CONTAINER(plugin),box);
    gtk_widget_show_all(content);gtk_widget_show_all(box);update(s);
}
XFCE_PANEL_PLUGIN_REGISTER(construct)
