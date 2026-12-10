package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCanvas;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCatalog;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCatalog.Item;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreLayout;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StorePreferences;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreState;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ChatHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.managers.ProfileManager;
import com.mentalfrostbyte.jello.managers.NotificationManager;
import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.managers.util.profile.ProfileStorage;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.util.text.StringTextComponent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Content store opened by the existing ClickGUI Client entry. All network work is off-thread. */
public final class ContentStoreScreen extends Screen implements StoreCanvas.Actions {
    private final StoreState state=new StoreState();
    private final StorePreferences preferences;
    private final OnlineConfigRepository repository=new OnlineConfigRepository();
    private final StoreCanvas canvas;
    private final Animation opening=new Animation(220,0);
    private final ExecutorService io=Executors.newSingleThreadExecutor(task->{Thread thread=new Thread(task,"jello-content-store-io");thread.setDaemon(true);return thread;});
    private CompletableFuture<?> pending;
    private Consumer<Object> success;
    private Consumer<Throwable> failure;
    private boolean closed;
    private List<OnlineConfigRepository.Entry> online=List.of();
    private long nextLocalSync;
    private int lastWidth=-1,lastHeight=-1;

    public ContentStoreScreen(){
        super("ClientScreen"); // Keep the existing logical screen/config identity.
        setListening(false);
        state.user=Minecraft.getInstance().getSession().getUsername();state.version=Client.FULL_VERSION;
        preferences=new StorePreferences(Client.getInstance().file.toPath().resolve("content-store.json"));
        canvas=new StoreCanvas(this,state,this);addToList(canvas);resize();rebuild();
        submit("Loading your collection…",()->{preferences.load();return Boolean.TRUE;},ignored->{state.applyVisuals=preferences.applyVisuals();rebuild();refresh();},
                error->{state.message("Store preferences: "+message(error),true);refresh();});
    }

    private ProfileManager profiles(){return Client.getInstance().moduleManager.getConfigurationManager();}
    private void notifyConfig(Consumer<NotificationManager> notification){
        NotificationManager manager=Client.getInstance().notificationManager;
        if(manager!=null)notification.accept(manager);
    }
    private void rebuild(){
        state.items=StoreCatalog.merge(profiles().getAllConfigs(),online,preferences.installations(),state.user);
        Profile current=profiles().getCurrentConfig();state.activeProfile=current==null?"":current.profileName;
        List<String> categories=StoreCatalog.categories(state.items);if(!categories.contains(state.category))state.category="All";
        nextLocalSync=System.currentTimeMillis()+1500;
    }
    private void resize(){if(widthA!=lastWidth||heightA!=lastHeight){lastWidth=widthA;lastHeight=heightA;canvas.layout(StoreLayout.fit(widthA,heightA));}}

    @Override public void refresh(){
        if(state.busy||closed)return;state.catalogueFailed=false;
        submit("Refreshing the community catalogue…",repository::listConfigs,result->{
            @SuppressWarnings("unchecked") List<OnlineConfigRepository.Entry> entries=(List<OnlineConfigRepository.Entry>)result;
            online=List.copyOf(entries);state.catalogueLoaded=true;state.catalogueFailed=false;rebuild();
            state.message(entries.isEmpty()?"No community configs yet. Your local collection is ready.":"Community catalogue refreshed.",false);
        },error->{state.catalogueFailed=true;state.catalogueLoaded=false;state.message("Catalogue unavailable: "+message(error),true);});
    }

    @Override public void activate(Item item){
        if(state.busy||closed||item==null)return;
        if(item.local()!=null){
            try{profiles().loadConfig(item.local(),state.applyVisuals);rebuild();state.message("Applied “"+item.title()+"”"+(state.applyVisuals?" with visuals.":"; current visuals kept."),false);}
            catch(Exception error){state.message("Could not apply config: "+message(error),true);}return;
        }
        if(item.remote()==null)return;state.busyItem=item.id();
        submit("Installing “"+item.title()+"”…",()->repository.download(item.remote()),result->{
            try{
                String name=availableImportName(StoreCatalog.displayName(item.remote().name()));
                Profile imported=profiles().importConfig(name+".json",(String)result);
                notifyConfig(notifications->notifications.notifyConfigDownloaded(imported.profileName));
                // Only an explicit successful import creates a receipt; a same-named local file is never assumed installed.
                try{preferences.recordInstallation(item.remote().path(),imported.profileName);}
                catch(IOException receiptError){rebuild();state.message("Installed as “"+imported.profileName+"”. Installation receipt could not be saved; find it in Local.",true);return;}
                rebuild();state.message("Installed “"+imported.profileName+"”. Choose Apply when you are ready.",false);
            }catch(Exception error){state.message("Could not install config: "+message(error),true);notifyConfig(notifications->notifications.notifyConfigDownloadFailed(item.title(),message(error)));}
        },error->{state.message("Install failed: "+message(error),true);notifyConfig(notifications->notifications.notifyConfigDownloadFailed(item.title(),message(error)));});
    }

    private String availableImportName(String requested){
        String name=requested;
        try{ProfileManager.validateConfigName(name);}catch(IllegalArgumentException invalid){name="Community Config";}
        if(profiles().getConfigByName(name)==null)return name;
        String stem=name.length()>48?name.substring(0,48):name;
        for(int suffix=1;suffix<10000;suffix++){String candidate=stem+" (Store "+suffix+")";if(profiles().getConfigByName(candidate)==null)return candidate;}
        throw new IllegalStateException("Too many local copies of this configuration.");
    }

    @Override public void saveCurrent(){
        if(state.busy||closed)return;
        Profile current=profiles().getCurrentConfig();String name=current==null?null:current.profileName;
        try{profiles().saveCurrent();rebuild();state.message("Current configuration saved.",false);notifyConfig(notifications->notifications.notifyConfigSaved(name));}
        catch(Exception error){state.message("Save failed: "+message(error),true);notifyConfig(notifications->notifications.notifyConfigSaveFailed(name,message(error)));}
    }
    @Override public void saveAs(String name){
        if(state.busy||closed)return;
        try{ProfileManager.validateConfigName(name);Profile created=profiles().saveCurrentAs(name);canvas.clearCollectionName();rebuild();state.message("Saved “"+created.profileName+"” to Local. Your active config is unchanged.",false);notifyConfig(notifications->notifications.notifyConfigSaved(created.profileName));}
        catch(Exception error){state.message("Could not save collection: "+message(error),true);notifyConfig(notifications->notifications.notifyConfigSaveFailed(name,message(error)));}
    }

    @Override public void setVisuals(boolean enabled){if(state.busy)return;
        submit("Saving visual preference…",()->{preferences.setApplyVisuals(enabled);return enabled;},result->{state.applyVisuals=(Boolean)result;state.message(enabled?"Applying configs will include their visuals.":"Applying configs will keep your current visuals.",false);},error->state.message("Could not save preference: "+message(error),true));}

    @Override public void export(Item item,boolean submitToRepository){
        if(state.busy||closed||item==null||item.local()==null)return;
        String requested=state.modal==StoreState.Modal.PUBLISH?canvas.collectionName().strip():"";String exportName=requested.isEmpty()?item.local().profileName:requested;
        JsonObject document;
        try{
            ProfileManager.validateConfigName(exportName);
            if(item.local()==profiles().getCurrentConfig())profiles().saveCurrent();
            JsonObject modules=ProfileStorage.copyModuleConfig(item.local().moduleConfig);
            document=new Profile(exportName,modules).saveToJson(new JsonObject());
        }catch(Exception error){state.message("Could not prepare export: "+message(error),true);return;}
        String json=new GsonBuilder().setPrettyPrinting().create().toJson(document);
        Path directory=profiles().getConfigDirectory().toPath().resolve("exports");
        submit("Exporting “"+exportName+"”…",()->{
            Files.createDirectories(directory);
            Path file=null;
            for(int index=0;index<10000;index++){
                Path candidate=directory.resolve(exportName+(index==0?"":" ("+index+")")+".json");
                try{Files.writeString(candidate,json,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);file=candidate;break;}
                catch(java.nio.file.FileAlreadyExistsException exists){/* Keep every existing export intact. */}
            }
            if(file==null)throw new IOException("Too many exports with this name.");
            return file;
        },result->{canvas.closeModal();Util.getOSType().openFile(directory.toFile());
            if(submitToRepository)Util.getOSType().openLink(OnlineConfigRepository.REPOSITORY_URL+"/upload/"+OnlineConfigRepository.REFERENCE+"/Config");
            state.message("Exported “"+((Path)result).getFileName()+"”."+(submitToRepository?" Review and submit it on GitHub.":""),false);
        },error->state.message("Export failed: "+message(error),true));
    }

    @Override public void openFolder(){if(state.busy||closed)return;Path folder=profiles().getConfigDirectory().toPath();
        submit("Opening the configuration folder…",()->{Files.createDirectories(folder);return folder;},result->Util.getOSType().openFile(((Path)result).toFile()),error->state.message("Could not open folder: "+message(error),true));}
    @Override public void openRecording(){if(!closed)Minecraft.getInstance().displayGuiScreen(new com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.RecordingHolder(new StringTextComponent("Recording")));}
    @Override public void openChat(){if(!closed)Minecraft.getInstance().displayGuiScreen(new ChatHolder(new StringTextComponent("Chat")));}
    @Override public void back(){if(!closed)Minecraft.getInstance().displayGuiScreen(new ClickGuiHolder(new StringTextComponent("Click GUI")));}
    @Override public void closeWindow(){if(!closed)Minecraft.getInstance().displayGuiScreen(null);}

    @FunctionalInterface private interface Work { Object call() throws Exception; }
    private void submit(String status,Work work,Consumer<Object> onSuccess,Consumer<Throwable> onFailure){
        if(state.busy||closed)return;state.busy=true;state.message(status,false);success=onSuccess;failure=onFailure;
        pending=CompletableFuture.supplyAsync(()->{try{return work.call();}catch(Exception error){throw new CompletionException(error);}},io);
    }
    private static String message(Throwable error){Throwable cause=error instanceof CompletionException&&error.getCause()!=null?error.getCause():error;return cause.getMessage()==null?"Please retry.":cause.getMessage();}

    @Override public void onFrame(){super.onFrame();resize();
        if(pending!=null&&pending.isDone()){
            CompletableFuture<?> done=pending;Consumer<Object> onSuccess=success;Consumer<Throwable> onFailure=failure;pending=null;success=null;failure=null;state.busy=false;state.busyItem="";
            if(closed)return;
            try{Object result=done.join();if(onSuccess!=null)onSuccess.accept(result);}catch(Throwable error){if(onFailure!=null)onFailure.accept(error);else state.message(message(error),true);}
        }
        if(!closed&&!state.busy&&System.currentTimeMillis()>=nextLocalSync)rebuild();
    }
    @Override public void updatePanelDimensions(int mouseX,int mouseY){resize();super.updatePanelDimensions(mouseX,mouseY);}
    @Override public void keyPressed(int key){if(key==Minecraft.getInstance().gameSettings.keyBindFullscreen.keyCode.getKeyCode()){super.keyPressed(key);return;}canvas.keyPressed(key);}
    @Override public void charTypedCodePoint(int point){canvas.charTypedCodePoint(point);}
    @Override public void charTyped(char value){canvas.charTyped(value);}
    @Override protected UiTransform getContentTransform(){return UiScreenLayout.openingTransform(widthA,heightA,opening.calcPercent());}
    @Override protected boolean usesGuiBlur(){return true;}
    @Override public void onShown(){opening.changeDirection(Animation.Direction.FORWARDS);opening.updateStartTime(0);super.onShown();}
    @Override public void draw(float opacity){float progress=opening.calcPercent();UiPrimitives.rect(0,0,widthA,heightA,com.mentalfrostbyte.jello.util.game.render.RenderUtil2.applyAlpha(0xFF010101,.25F*progress));super.draw(progress);}
    @Override public void onRemoved(){closed=true;if(pending!=null)pending.cancel(true);io.shutdownNow();canvas.close();super.onRemoved();}
}
