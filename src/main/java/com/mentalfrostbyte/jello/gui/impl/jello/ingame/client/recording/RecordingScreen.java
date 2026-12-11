package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreLayout;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ChatHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClientHolder;
import com.mentalfrostbyte.jello.util.client.recording.*;
import com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.util.text.StringTextComponent;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Native Recording app: real source footage, non-destructive editing and cancellable local export. */
public final class RecordingScreen extends Screen {
    private final RecordingState state=new RecordingState();
    private final RecordingService service=RecordingService.get();
    private final RecordingCanvas canvas;
    private final Animation opening=new Animation(200,0);
    private final ExecutorService io=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"sigma-recording-library");t.setDaemon(true);return t;});
    private CompletableFuture<?> pending;
    private Consumer<Object> completed;
    private boolean closed,wasDraining;
    private int lastWidth=-1,lastHeight=-1;
    private long nextRefresh,lastPlaybackNanos;
    private double outputPlayhead;
    private ExportJob.State previousJobState;

    public RecordingScreen() {
        super("RecordingScreen");setListening(false);
        state.user=Minecraft.getInstance().getSession().getUsername();state.version=Client.FULL_VERSION;
        service.prepareEncoder();
        canvas=new RecordingCanvas(this,state,this,service);addToList(canvas);resize();refresh();
    }
    public void resizeViewport(){setWidthA(com.mentalfrostbyte.jello.managers.GuiManager.getScreenWidth());setHeightA(com.mentalfrostbyte.jello.managers.GuiManager.getScreenHeight());resize();}
    private void resize(){if(widthA!=lastWidth||heightA!=lastHeight){lastWidth=widthA;lastHeight=heightA;canvas.layout(StoreLayout.fit(widthA,heightA),widthA,heightA);}}
    private interface Work {Object run() throws Exception;}
    private void submit(Work work,Consumer<Object> success) {
        if(state.busy||closed)return;state.busy=true;completed=success;
        pending=CompletableFuture.supplyAsync(()->{try{return work.run();}catch(Exception ex){throw new CompletionException(ex);}},io);
    }
    void refresh(){if(state.busy||closed||service.isBusy()&&!service.isRecording())return;
        submit(service::list,result->{@SuppressWarnings("unchecked") List<RecordingEntry> entries=(List<RecordingEntry>)result;
            state.entries=List.copyOf(entries);nextRefresh=System.currentTimeMillis()+3000;});}
    void open(RecordingEntry entry) {
        if(entry==null||state.busy)return;
        state.selected=entry;state.timeline=new ClipTimeline(entry.durationMillis());state.undo.clear();state.splits.clear();
        state.exportWidth=entry.width();state.exportHeight=entry.height();state.exportFps=entry.fps();
        state.includeHud=entry.hasHud();state.dirty=false;state.hiddenUi=false;state.playing=false;state.scroll=0;state.killScroll=0;
        state.page=RecordingState.Page.EDITOR;outputPlayhead=0;canvas.clearFocus();
    }
    void record() {
        if(state.busy)return;
        if(service.isRecording()) {
            confirm("Stop recording?","The captured footage will be saved in your recording library.","Stop & save",()->{service.stop();wasDraining=true;state.message("Saving the recording…",false);});
        } else if(!service.isBusy()) {
            if(service.start()){state.message("Recording started. Close the window to play; return here to stop and save.",false);}
            else state.message(service.lastError()==null?"Join a world before starting a recording.":service.lastError(),true);
        }
    }
    void rename(RecordingEntry entry) {
        if(state.busy)return;state.selected=entry;state.renameDialog=true;state.playing=false;canvas.beginRename(entry.name());
    }
    void saveRename(String value) {
        RecordingEntry source=state.selected;
        submit(()->service.rename(source,value.strip()),result->{RecordingEntry renamed=(RecordingEntry)result;state.selected=renamed;state.closeDialog();
            state.entries=state.entries.stream().map(e->e.id().equals(renamed.id())?renamed:e).toList();state.message("Recording renamed.",false);nextRefresh=0;});
    }
    private record Deletion(List<RecordingEntry> entries,String error) { }
    void delete(RecordingEntry entry) {
        if(entry==null||state.busy||!service.canDeleteRecordings())return;
        confirm("Delete recording?","Permanently delete “"+entry.name()+"” and both captured tracks? Completed exports are kept.","Delete",()->{
            if(state.busy||!service.canDeleteRecordings()){state.message("Stop recording and wait for exports before deleting a recording.",true);return;}
            canvas.invalidateRecording(entry.id());state.message("Deleting recording…",false);
            submit(()->{String failure=null;try{service.delete(entry);}catch(Exception ex){failure=message(ex);}
                return new Deletion(service.list(),failure);},result->{Deletion deleted=(Deletion)result;
                state.entries=List.copyOf(deleted.entries);nextRefresh=System.currentTimeMillis()+3000;
                if(deleted.error!=null||deleted.entries.stream().anyMatch(e->e.id().equals(entry.id())))canvas.restoreRecording(entry.id());
                if(state.selected!=null&&state.selected.id().equals(entry.id())){state.selected=null;state.timeline=null;state.undo.clear();state.splits.clear();state.dirty=false;state.playing=false;}
                state.message(deleted.error==null?"Recording deleted.":deleted.error,deleted.error!=null);
            });
        });
    }
    void openFolder() {
        submit(()->{Files.createDirectories(service.directory());return service.directory();},path->Util.getOSType().openFile(((java.nio.file.Path)path).toFile()));
    }
    void navigate(ClientAppChrome.Section section) {
        if(section==ClientAppChrome.Section.RECORDING)return;
        leave(()->Minecraft.getInstance().displayGuiScreen(section==ClientAppChrome.Section.CHAT?
                new ChatHolder(new StringTextComponent("Chat")):new ClientHolder(new StringTextComponent("Client"))),"Leave Recording?");
    }
    void back() {
        if(state.modal()){state.closeDialog();canvas.clearFocus();return;}
        if(state.page==RecordingState.Page.EDITOR)backToLibrary();
        else if(state.page==RecordingState.Page.CAPTURE){state.page=RecordingState.Page.LIST;state.scroll=0;canvas.clearFocus();}
        else if(state.page==RecordingState.Page.SETTINGS){state.page=RecordingState.Page.EDITOR;state.scroll=0;canvas.clearFocus();}
        else if(state.page==RecordingState.Page.EXPORTING){if(state.job!=null&&!state.job.isDone())cancelExport();else backToLibrary();}
        else leave(()->Minecraft.getInstance().displayGuiScreen(new ClickGuiHolder(new StringTextComponent("Click GUI"))),"Return to Click GUI?");
    }
    private void backToLibrary(){
        Runnable back=()->{canvas.releasePreviewReaderAsync();state.page=RecordingState.Page.LIST;state.selected=null;state.timeline=null;state.hiddenUi=false;state.playing=false;state.dirty=false;state.scroll=0;state.undo.clear();state.splits.clear();canvas.clearFocus();refresh();};
        if(state.dirty)confirm("Discard clip changes?","This editing session will be discarded. Your original recording and completed exports are kept.","Discard changes",back);
        else back.run();
    }
    void closeWindow() {leave(()->Minecraft.getInstance().displayGuiScreen(null),"Return to the game?");}
    private void leave(Runnable action,String title) {
        boolean exporting=state.job!=null&&!state.job.isDone();
        if(!exporting&&!state.dirty){state.playing=false;action.run();return;}
        confirm(exporting?"Cancel export and leave?":"Discard changes and leave?",exporting?
                "The unfinished video will be removed. Your original recording is kept.":
                "The editing session will be discarded. The source recording is kept.",exporting?"Cancel and leave":"Discard changes",()->{if(state.job!=null&&!state.job.isDone())state.job.cancel();action.run();});
    }
    void confirm(String title,String body,String label,Runnable action) {
        state.playing=false;state.dialogTitle=title;state.dialogBody=body;state.confirmLabel=label;state.confirm=action;canvas.clearFocus();
    }
    void executeConfirmation(){Runnable action=state.confirm;state.closeDialog();if(action!=null)action.run();}
    void settings(){if(state.timeline==null||state.timeline.outputDurationMillis()<=0)return;state.playing=false;state.hiddenUi=false;state.page=RecordingState.Page.SETTINGS;state.scroll=0;canvas.clearFocus();}
    void captureSettings(){if(state.busy||!service.canChangePreferences())return;state.page=RecordingState.Page.CAPTURE;state.scroll=0;canvas.beginSettings();service.prepareEncoder();}
    void changeCapture(CaptureOptions options){
        if(state.busy)return;
        try{service.captureOptions(options);canvas.captureSaved();service.prepareEncoder();state.message("Recording settings saved.",false);}
        catch(Exception error){state.message(message(error),true);}
    }
    void bitrate(String value){
        if(state.busy||!service.canChangePreferences())return;
        try{String input=value==null?"":value.strip();
            int rate=input.equalsIgnoreCase("auto")?0:Integer.parseInt(input);
            if(rate<0||rate>CaptureOptions.MAX_BITRATE_KBPS)throw new IllegalArgumentException();
            CaptureOptions before=service.captureOptions();
            changeCapture(new CaptureOptions(before.width(),before.height(),before.fps(),rate));}
        catch(Exception error){state.message("Enter 1–200000 Kbps, or 0 / Auto for automatic quality.",true);}
    }
    void recordingKey(int key){
        if(state.busy)return;
        try{RecordingPreferences before=service.preferences();service.savePreferences(new RecordingPreferences(before.capture(),key,before.saveDirectory()));
            state.message(key<0?"Recording shortcut cleared.":"Recording shortcut saved. Use it in-game to start or stop.",false);}
        catch(Exception error){state.message(message(error),true);}
    }
    void saveDirectory(String value){
        if(state.busy)return;
        try{String path=value==null?"":value.strip();
            if(!path.isEmpty())path=java.nio.file.Path.of(path).toAbsolutePath().normalize().toString();
            RecordingPreferences before=service.preferences();RecordingPreferences next=new RecordingPreferences(before.capture(),before.toggleKey(),path);
            state.message("Checking recordings folder…",false);
            submit(()->{service.savePreferences(next);return service.list();},result->{
                @SuppressWarnings("unchecked") List<RecordingEntry> entries=(List<RecordingEntry>)result;state.entries=List.copyOf(entries);
                canvas.directorySaved();service.prepareEncoder();nextRefresh=0;state.message("Recording folder saved. Existing recordings stay in their original folder.",false);
            });
        }catch(Exception error){state.message(message(error),true);}
    }
    void startExport() {
        if(state.selected==null||state.timeline==null||state.timeline.outputDurationMillis()<=0)return;
        try {state.job=service.export(state.selected,state.timeline.copy(),new ExportOptions(state.exportWidth,state.exportHeight,state.exportFps,state.includeHud,ExportOptions.Format.AUTO));
            state.page=RecordingState.Page.EXPORTING;state.playing=false;state.scroll=0;previousJobState=null;
        } catch(Exception ex){state.message(message(ex),true);}
    }
    void cancelExport(){confirm("Cancel export?","The unfinished video will be removed. Your source recording and edit remain available.","Cancel export",()->{if(state.job!=null)state.job.cancel();});}
    void openExport(){if(state.job!=null&&state.job.output()!=null&&state.job.state()==ExportJob.State.COMPLETED)Util.getOSType().openFile(state.job.output().getParent().toFile());}
    void seek(long sourceMillis) {
        if(state.timeline==null)return;state.timeline.setPlayheadMillis(sourceMillis);outputPlayhead=state.timeline.outputTimeAt(state.timeline.playheadMillis());lastPlaybackNanos=System.nanoTime();
    }
    void play(){if(state.timeline==null||state.timeline.outputDurationMillis()<=0)return;
        if(!state.playing&&outputPlayhead>=state.timeline.outputDurationMillis()-1){outputPlayhead=0;state.timeline.setPlayheadMillis(state.timeline.sourceTimeAt(0));}
        state.playing=!state.playing;lastPlaybackNanos=System.nanoTime();}
    void step(int direction) {if(state.timeline==null)return;state.playing=false;seek(state.timeline.playheadMillis()+direction*Math.max(1,1000/Math.max(1,state.selected.fps())));}
    void setIn(){mutate(()->state.timeline.setInMillis(state.timeline.playheadMillis()));}
    void setOut(){mutate(()->state.timeline.setOutMillis(state.timeline.playheadMillis()));}
    void speed(double speed){mutate(()->state.timeline.setSpeed(speed));}
    private void mutate(Runnable edit){if(state.timeline==null)return;state.remember();state.playing=false;
        try{edit.run();seek(state.timeline.playheadMillis());}catch(IllegalArgumentException ex){undo();state.message(message(ex),true);}}
    void split(){if(state.timeline==null)return;long p=state.timeline.playheadMillis();
        if(p<=state.timeline.inMillis()||p>=state.timeline.outMillis()||state.splits.contains(p))return;
        state.remember();state.splits.add(p);state.splits.sort(Long::compare);state.message("Split added. Seek inside a segment, then choose Cut.",false);}
    void cut(){if(state.timeline==null)return;
        long p=state.timeline.playheadMillis(),start=state.timeline.inMillis(),end=state.timeline.outMillis();
        for(long boundary:state.splits)if(boundary<=p)start=Math.max(start,boundary);else{end=Math.min(end,boundary);break;}
        if(start==state.timeline.inMillis()&&end==state.timeline.outMillis()){state.message("Add a Split first, then Cut the segment at the playhead.",true);return;}
        long from=start,to=end;mutate(()->state.timeline.addRemovedRange(from,to));
    }
    void undo(){if(state.undo.isEmpty())return;RecordingState.Edit edit=state.undo.pop();state.timeline=edit.timeline();state.splits.clear();state.splits.addAll(edit.splits());state.playing=false;state.dirty=!state.undo.isEmpty();seek(state.timeline.playheadMillis());}
    void reset(){confirm("Reset this clip?","Clear the In/Out range, cuts, splits and speed. You can undo this reset.","Reset clip",()->mutate(()->{state.timeline.reset();state.splits.clear();}));}
    void jumpKill(int direction){if(state.selected==null)return;long p=state.timeline.playheadMillis();List<Long> kills=state.selected.kills();
        if(direction>0){for(long marker:kills)if(marker>p+50){seek(marker);return;}}
        else for(int i=kills.size()-1;i>=0;i--)if(kills.get(i)<p-50){seek(kills.get(i));return;}}

    @Override public void onFrame(){super.onFrame();resize();canvas.onFrame();
        if(pending!=null&&pending.isDone()) {CompletableFuture<?> done=pending;Consumer<Object> callback=completed;pending=null;completed=null;state.busy=false;
            if(!closed)try{Object result=done.join();if(callback!=null)callback.accept(result);}catch(Exception ex){state.message(message(ex),true);nextRefresh=System.currentTimeMillis()+5000;}}
        if(closed)return;
        if(wasDraining&&!service.isBusy()){wasDraining=false;nextRefresh=0;state.message(service.lastError()==null?"Recording saved.":service.lastError(),service.lastError()!=null);}
        if(state.page==RecordingState.Page.LIST&&!state.busy&&!state.modal()&&System.currentTimeMillis()>=nextRefresh)refresh();
        if(state.playing&&state.timeline!=null){long now=System.nanoTime();outputPlayhead+=Math.min(250,(now-lastPlaybackNanos)/1_000_000.0);lastPlaybackNanos=now;
            if(outputPlayhead>=state.timeline.outputDurationMillis()){outputPlayhead=state.timeline.outputDurationMillis();state.playing=false;}
            state.timeline.setPlayheadMillis(state.timeline.sourceTimeAt((long)outputPlayhead));}
        if(state.job!=null&&state.job.state()!=previousJobState){previousJobState=state.job.state();
            if(previousJobState==ExportJob.State.FAILED)state.message("Export failed: "+state.job.error(),true);
            if(previousJobState==ExportJob.State.COMPLETED)state.message("Video exported successfully.",false);}
    }
    private static String message(Throwable error){Throwable t=error;while(t.getCause()!=null&&(t instanceof CompletionException||t instanceof java.util.concurrent.ExecutionException))t=t.getCause();return t.getMessage()==null?"Please try again.":t.getMessage();}
    @Override public void updatePanelDimensions(int mx,int my){resize();super.updatePanelDimensions(mx,my);}
    @Override public void keyPressed(int key){if(!canvas.isBindingKey()&&key==Minecraft.getInstance().gameSettings.keyBindFullscreen.keyCode.getKeyCode()){super.keyPressed(key);return;}canvas.keyPressed(key);}
    @Override public void charTypedCodePoint(int point){canvas.charTypedCodePoint(point);}
    @Override public void charTyped(char value){canvas.charTyped(value);}
    @Override protected UiTransform getContentTransform(){return UiScreenLayout.openingTransform(widthA,heightA,opening.calcPercent());}
    @Override protected boolean usesGuiBlur(){return true;}
    @Override public void onShown(){opening.changeDirection(Animation.Direction.FORWARDS);opening.updateStartTime(0);super.onShown();}
    @Override public void draw(float opacity){float progress=opening.calcPercent();UiPrimitives.rect(0,0,widthA,heightA,(Math.round(0x40*progress)<<24)|0x010101);super.draw(progress);}
    @Override public void onRemoved(){closed=true;if(pending!=null)pending.cancel(true);if(state.job!=null&&!state.job.isDone())state.job.cancel();io.shutdownNow();canvas.close();super.onRemoved();}
}
