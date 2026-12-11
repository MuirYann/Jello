package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording;

import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreArtwork;
import com.mentalfrostbyte.jello.util.client.recording.RecordingEntry;
import com.mentalfrostbyte.jello.util.client.recording.RecordingService;
import com.mentalfrostbyte.jello.util.game.render.SafeTextureUploader;
import org.newdawn.slick.opengl.Texture;

import java.awt.image.BufferedImage;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded asynchronous decode. Only the render thread uploads/releases owned GL textures. */
final class RecordingImages implements AutoCloseable {
    private record Key(String id,boolean hud,long frame) { }
    private record Loaded(Key key,BufferedImage image,boolean thumbnail) { }
    private final RecordingService service;
    private final ExecutorService decoder=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"sigma-recording-preview");t.setDaemon(true);return t;});
    private final Map<Key,Texture> thumbnails=new LinkedHashMap<>(16,.75F,true);
    private CompletableFuture<Loaded> pending;
    private Texture preview;
    private Key previewKey;
    private boolean closed;
    private String error="";
    private final Set<String> invalidated=new HashSet<>();
    RecordingImages(RecordingService service){this.service=service;}
    void invalidate(String id){
        if(id==null)return;invalidated.add(id);
        thumbnails.entrySet().removeIf(entry->{if(!entry.getKey().id.equals(id))return false;entry.getValue().release();return true;});
        if(previewKey!=null&&previewKey.id.equals(id)){if(preview!=null)preview.release();preview=null;previewKey=null;}
        if(pending!=null){pending.cancel(true);pending=null;}
    }
    void restore(String id){if(id!=null)invalidated.remove(id);}
    void releaseVideoReaderAsync(){java.util.concurrent.CompletableFuture.runAsync(service::closePreviewReader);}
    void onFrame(){if(pending==null||!pending.isDone())return;CompletableFuture<Loaded> done=pending;pending=null;
        try{Loaded loaded=done.join();if(closed||loaded.image==null||invalidated.contains(loaded.key.id))return;
            Texture texture=SafeTextureUploader.upload("recording-"+loaded.key.id,loaded.image,false);
            if(texture==null){error="Could not upload the preview frame.";return;}
            if(loaded.thumbnail){Texture old=thumbnails.put(loaded.key,texture);if(old!=null)old.release();
                while(thumbnails.size()>12){Iterator<Texture> it=thumbnails.values().iterator();it.next().release();it.remove();}}
            else{if(preview!=null)preview.release();preview=texture;previewKey=loaded.key;}
            error="";
        }catch(Exception ex){error="Preview unavailable. Reopen the recording or check its local files.";}
    }
    boolean draw(RecordingEntry entry,long time,boolean hud,boolean thumbnail,float x,float y,float width,float height,float radius) {
        if(closed||entry==null||entry.frameCount()==0||invalidated.contains(entry.id()))return false;
        Key key=new Key(entry.id(),hud&&entry.hasHud(),thumbnail?0:Math.max(0,time)*Math.max(1,entry.fps())/1000);
        Texture texture=thumbnail?thumbnails.get(key):key.equals(previewKey)?preview:null;
        if(texture==null&&pending==null){long millis=thumbnail?0:time;int maxWidth=thumbnail?320:1280,maxHeight=thumbnail?180:720;
            pending=CompletableFuture.supplyAsync(()->{try{return new Loaded(key,service.readPreviewFrame(entry,millis,key.hud,maxWidth,maxHeight),thumbnail);}catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}},decoder);}
        if(texture==null&&!thumbnail&&previewKey!=null&&previewKey.id.equals(key.id)&&previewKey.hud==key.hud)texture=preview;
        if(texture==null)return false;
        float ratio=texture.getImageWidth()/(float)texture.getImageHeight();
        float w=Math.min(width,height*ratio),h=w/ratio;
        StoreArtwork.drawTexture(texture,x+(width-w)/2,y+(height-h)/2,w,h,radius,1);
        return true;
    }
    String error(){return error;}
    @Override public void close(){closed=true;if(pending!=null)pending.cancel(true);decoder.shutdownNow();releaseVideoReaderAsync();
        if(preview!=null){preview.release();preview=null;}for(Texture texture:thumbnails.values())texture.release();thumbnails.clear();}
}
