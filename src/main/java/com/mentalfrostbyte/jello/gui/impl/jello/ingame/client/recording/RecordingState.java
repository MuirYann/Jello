package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording;

import com.mentalfrostbyte.jello.util.client.recording.ClipTimeline;
import com.mentalfrostbyte.jello.util.client.recording.ExportJob;
import com.mentalfrostbyte.jello.util.client.recording.RecordingEntry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Transient editor state. Kept outside module profiles and retained across window/DPI resize. */
final class RecordingState {
    enum Page { LIST, CAPTURE, EDITOR, SETTINGS, EXPORTING }
    enum Filter { ALL, KILLS }
    record Edit(ClipTimeline timeline,List<Long> splits) { }
    Page page=Page.LIST;
    Filter filter=Filter.ALL;
    List<RecordingEntry> entries=List.of();
    RecordingEntry selected;
    ClipTimeline timeline;
    final List<Long> splits=new ArrayList<>();
    final Deque<Edit> undo=new ArrayDeque<>();
    String query="",status="",dialogTitle="",dialogBody="",confirmLabel="Confirm",menu="";
    String user="",version="";
    boolean busy,playing,hiddenUi,includeHud=true,statusError,renameDialog,dirty,oldestFirst;
    boolean showKills=true;
    int exportWidth,exportHeight,exportFps=30;
    long statusUntil;
    float scroll,killScroll;
    Runnable confirm;
    ExportJob job;
    void message(String text,boolean error) {status=text;statusError=error;statusUntil=System.currentTimeMillis()+6500;}
    boolean modal() {return confirm!=null||renameDialog;}
    void closeDialog() {confirm=null;renameDialog=false;dialogTitle="";dialogBody="";}
    void remember() {undo.push(new Edit(timeline.copy(),List.copyOf(splits)));while(undo.size()>40)undo.removeLast();dirty=true;}
    List<RecordingEntry> visible() {
        java.util.stream.Stream<RecordingEntry> stream=entries.stream().filter(e->
                (filter==Filter.ALL||!e.kills().isEmpty())&&(e.name()+" "+e.server()).toLowerCase(java.util.Locale.ROOT).contains(query.toLowerCase(java.util.Locale.ROOT)));
        if(oldestFirst)stream=stream.sorted(java.util.Comparator.comparingLong(RecordingEntry::createdAt));
        return stream.toList();
    }
}
