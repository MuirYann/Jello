package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientUiMotion;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreLayout;
import com.mentalfrostbyte.jello.util.client.recording.*;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome.*;

/** Four surfaces of the same client app. Painted and interactive geometry use the same logical pixels. */
final class RecordingCanvas extends CustomGuiScreen implements AutoCloseable {
    private record Hit(String id,UiRect box,String label,Runnable action,boolean enabled) { }
    private enum Drag { NONE, SEEK, IN, OUT, FPS }
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("MMM d, yyyy  ·  HH:mm").withZone(ZoneId.systemDefault());
    // Dark paint belongs only to footage letterboxing and labels drawn over the video.
    private static final int MEDIA=0xFF111923, MEDIA_INK=0xFFFFFFFF, MEDIA_SHADE=0x99000000;
    private final RecordingState state;
    private final RecordingScreen actions;
    private final RecordingService service;
    private final RecordingImages images;
    private final TextField search,nameField,directoryField,bitrateField;
    private UiRect settingsClip;
    private boolean bindingKey;
    private final List<Hit> hits=new ArrayList<>();
    private final ClientUiMotion motion=new ClientUiMotion();
    private StoreLayout layout;
    private int keyboard=-1;
    private double mx=-1,my=-1;
    private Hit pressed;
    private Drag drag=Drag.NONE;
    private UiRect clip,timelineRect,fpsRect,killsRect,scrollRect,speedButtonRect,previewRect;
    private float contentHeight,scrollViewport,killViewport;
    private String tooltip="";
    private long tooltipSince;

    RecordingCanvas(CustomGuiScreen parent,RecordingState state,RecordingScreen actions,RecordingService service) {
        super(parent,"recording-canvas",0,0,1,1);setListening(false);
        this.state=state;this.actions=actions;this.service=service;images=new RecordingImages(service);
        ColorHelper colors=new ColorHelper(0,0,0,TEXT);
        search=new TextField(this,"recording-search",0,0,100,36,colors,"","Search recordings or servers…",ResourceRegistry.JelloLightFont14);
        nameField=new TextField(this,"recording-name",0,0,100,36,colors,"","Recording name",ResourceRegistry.JelloLightFont18);
        directoryField=new TextField(this,"recording-directory",0,0,100,32,colors,service.preferences().saveDirectory(),"Default recordings folder",ResourceRegistry.JelloLightFont14);
        bitrateField=new TextField(this,"recording-bitrate",0,0,100,30,colors,"","1–200000 Kbps · 0 = Auto",ResourceRegistry.JelloLightFont14);
        for(TextField field:List.of(search,nameField,directoryField,bitrateField)){field.setListening(false);field.setRoundedThingy(false);addToList(field);}
        search.addChangeListener(field->{state.query=field.getText()==null?"":field.getText();state.scroll=0;keyboard=-1;});
        syncBounds();
    }
    void layout(StoreLayout layout,int width,int height){this.layout=layout;pressed=null;drag=Drag.NONE;syncBounds();}
    private boolean editor(){return state.page==RecordingState.Page.EDITOR;}
    private void syncBounds(){if(layout==null)return;
        setXA(layout.x());setYA(layout.y());setWidthA(layout.width());setHeightA(layout.height());
        boolean browse=state.page==RecordingState.Page.LIST&&!state.modal();
        search.setSelfVisible(browse);put(search,layout.contentX()+30,listSearchY()+1,Math.max(1,layout.contentWidth()-139),34);
        if(!browse)search.setFocused(false);
        nameField.setSelfVisible(state.renameDialog);int dw=dialogWidth(),dh=dialogHeight();
        put(nameField,(widthA-dw)/2+28,(heightA-dh)/2+(dh<220?58:91),Math.max(1,dw-56),34);if(!state.renameDialog)nameField.setFocused(false);
        boolean settings=state.page==RecordingState.Page.CAPTURE&&!state.modal();
        directoryField.setSelfVisible(settings);bitrateField.setSelfVisible(settings);
        if(!settings){directoryField.setFocused(false);bitrateField.setFocused(false);bindingKey=false;}
    }
    private int headerLine(){return heightA<320?62:70;}
    private int listSearchY(){return heightA<320?74:87;}
    private int listFiltersY(){return heightA<320?116:139;}
    private int listTop(){return heightA<320?154:178;}
    private int dialogWidth(){return Math.min(440,widthA-32);}
    private int dialogHeight(){return Math.min(state.renameDialog?244:228,heightA-24);}
    private static void put(CustomGuiScreen c,int x,int y,int w,int h){c.setXA(x);c.setYA(y);c.setWidthA(w);c.setHeightA(h);}
    void clearFocus(){for(TextField field:List.of(search,nameField,directoryField,bitrateField))field.setFocused(false);bindingKey=false;keyboard=-1;state.menu="";pressed=null;drag=Drag.NONE;}
    boolean isBindingKey(){return bindingKey;}
    void beginSettings(){clearFocus();directoryField.setText(service.preferences().saveDirectory());bitrateField.setText(Integer.toString(service.captureOptions().bitrateKbps()));}
    void captureSaved(){bitrateField.setText(Integer.toString(service.captureOptions().bitrateKbps()));}
    void directorySaved(){directoryField.setText(service.preferences().saveDirectory());directoryField.setFocused(false);}
    private void bindKey(){clearFocus();bindingKey=true;}
    private void changeCapture(CaptureOptions value){actions.changeCapture(value);}
    void beginRename(String name){syncBounds();nameField.setText(name);nameField.setFocused(true);nameField.method13148();keyboard=-1;}
    void onFrame(){syncBounds();images.onFrame();}
    void invalidateRecording(String id){images.invalidate(id);}
    void restoreRecording(String id){images.restore(id);}
    void releasePreviewReaderAsync(){images.releaseVideoReaderAsync();}
    @Override public void updatePanelDimensions(int x,int y){syncBounds();var p=screenToLocal(x,y);mx=p.x();my=p.y();if(drag!=Drag.NONE)dragTo(mx);super.updatePanelDimensions(x,y);}

    @Override public void draw(float opacity) {
        if(layout==null||UiDrawContext.current()==null)return;syncBounds();hits.clear();clip=null;settingsClip=null;timelineRect=null;fpsRect=null;killsRect=null;scrollRect=null;speedButtonRect=null;previewRect=null;
        UiDrawContext context=UiDrawContext.current();
        try(UiDrawContext.Scope ignored=context.push()) {
            context.translate(xA,yA);ClientAppChrome.window(layout);
            context.pushClip(new UiRect(0,0,widthA,heightA));
            paintSidebar();paintHeader();
            switch(state.page){case LIST->paintList();case CAPTURE->paintCaptureSettings();case EDITOR->paintEditor();case SETTINGS->paintSettings();case EXPORTING->paintExport();}
            if(!state.menu.isEmpty()&&!state.modal()){hits.clear();clip=null;paintSpeedMenu();}
            if(state.modal()){hits.clear();clip=null;rect(0,0,widthA,heightA,14,0x663E5268);paintDialog();}
            if(keyboard>=0&&keyboard<hits.size()){Hit h=hits.get(keyboard);if(h.enabled)UiPrimitives.stroke((float)h.box.x()-2,(float)h.box.y()-2,(float)h.box.width()+4,(float)h.box.height()+4,8,1.5F,ACCENT);}
            if(search.isSelfVisible())search.render(context,opacity);
            if(nameField.isSelfVisible())nameField.render(context,opacity);
            if(settingsClip!=null&&!state.modal())try(UiDrawContext.Scope fields=context.push()){
                context.pushClip(settingsClip);
                if(directoryField.isSelfVisible())directoryField.render(context,opacity);
                if(bitrateField.isSelfVisible())bitrateField.render(context,opacity);
            }
            if(!state.hiddenUi||state.modal()){paintStatus();paintTooltip();}
        }
    }
    private void paintSidebar() {
        ClientAppChrome.sidebar(layout,Section.RECORDING,state.user,state.version,mx,my,(box,section)->hit("nav-"+section,box,section.name(),()->actions.navigate(section),true));
        if(heightA<360)iconButton("return-game",layout.iconSidebar()?20:layout.sidebar()-32,layout.iconSidebar()?58:18,24,"close","Return to game",actions::closeWindow,true);
        else {float gameX=layout.iconSidebar()?20:18,gameY=heightA>490?heightA-162:heightA-96;
            textButton("return-game",gameX,gameY,layout.sidebar()-gameX-10,28,layout.iconSidebar()?"×":"Return to game",actions::closeWindow);}
        if(heightA>490){int y=heightA-126;if(!layout.iconSidebar())text("Recordings folder",28,y+10,10,QUIET);
            else icon("record",24,y+9,15,QUIET);
            hit("sidebar-folder",new UiRect(12,y,layout.sidebar()-24,34),"Open recordings folder",actions::openFolder,!state.busy);}
    }
    private void paintHeader(){float x=layout.contentX(),w=layout.contentWidth();
        iconButton(editor()?"editor-back":"back",x,20,30,"back","Back",actions::back,true);
        String title=switch(state.page){case LIST->w<300?"Library":"Recording";case CAPTURE->"Settings";case EDITOR->state.hiddenUi?"Preview":"Clip editor";case SETTINGS->w<300?"Export":"Export settings";case EXPORTING->state.job==null?"Exporting":switch(state.job.state()){case COMPLETED->"Exported";case CANCELLED->"Cancelled";case FAILED->"Export failed";default->"Exporting";};};
        float actionW=editor()?96:state.page==RecordingState.Page.LIST?(w<340?72:126):state.page==RecordingState.Page.EXPORTING&&state.job!=null&&!state.job.isDone()?112:96;
        text(fit(title,w<340?16:21,(int)(w-actionW-50-(state.page==RecordingState.Page.LIST?34:0))),x+39,25,w<340?16:21,TEXT);
        float bx=x+w-actionW;
        if(state.page==RecordingState.Page.LIST){boolean active=service.isRecording();CaptureOptions capture=service.captureOptions();
            iconButton("capture-settings",bx-34,23,28,"settings","Recording Settings · "+capture.height()+"p · "+capture.fps()+" FPS",actions::captureSettings,service.canChangePreferences());
            boolean preparing=!active&&service.encoderPreparing();
            button("record",bx,20,actionW,34,active?"Stop & save":service.isBusy()?"Saving…":preparing?"Preparing…":"● Record",!active,(!service.isBusy()||active)&&!preparing,actions::record);}
        else if(state.page==RecordingState.Page.CAPTURE)button("capture-back",bx,20,actionW,34,"Done",true,true,actions::back);
        else if(editor())button(state.hiddenUi?"enable-ui":"hide-ui",bx,20,actionW,34,state.hiddenUi?"Show tools":"Preview · H",false,true,()->{state.hiddenUi=!state.hiddenUi;state.scroll=0;});
        else if(state.page==RecordingState.Page.SETTINGS)button("export",bx,20,actionW,34,"↑ Export",true,state.timeline!=null&&state.timeline.outputDurationMillis()>0,actions::startExport);
        else if(state.job!=null&&!state.job.isDone())outline("cancel-export",bx,20,actionW,34,"Cancel export",DANGER,actions::cancelExport);
        else button("export-back",bx,20,actionW,34,"Recordings",false,true,actions::back);
        rect(x,headerLine(),w,1,0,BORDER);
    }
    private void paintList(){float x=layout.contentX(),w=layout.contentWidth(),searchY=listSearchY();
        float searchW=w-103;rect(x,searchY,searchW,36,8,FIELD);icon("search",x+10,searchY+11,14,QUIET);
        if(search.isFocused())UiPrimitives.stroke(x,searchY,searchW,36,8,1,ACCENT);
        button("sort",x+w-95,searchY,95,36,state.oldestFirst?"Oldest first":"Newest first",false,true,()->{state.oldestFirst=!state.oldestFirst;state.scroll=0;});
        float filtersY=listFiltersY();
        pill("filter-all",x,filtersY,100,"All recordings",state.filter==RecordingState.Filter.ALL,()->{state.filter=RecordingState.Filter.ALL;state.scroll=0;});
        pill("filter-kills",x+108,filtersY,88,"With kills",state.filter==RecordingState.Filter.KILLS,()->{state.filter=RecordingState.Filter.KILLS;state.scroll=0;});
        if(w>400)text(state.entries.size()+" recordings",x+w-100,filtersY+6,10,QUIET);
        float y=listTop(),h=Math.max(1,heightA-y-16);List<RecordingEntry> entries=state.visible();
        UiRect bounds=new UiRect(x,y,w,h);scrollRect=bounds;scrollViewport=h;
        boolean recording=service.isRecording()||service.isBusy(),preparing=!recording&&service.encoderPreparing();float banner=recording||preparing?66:0,rowHeight=w<390?184:124;
        contentHeight=entries.isEmpty()?Math.max(220,banner+220):banner+entries.size()*rowHeight;
        state.scroll=StoreLayout.clampScroll(state.scroll,contentHeight,h);
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()) {
            UiDrawContext.current().pushClip(bounds);clip=bounds;float rowY=y-state.scroll;
            if(recording||preparing){rect(x,rowY,w,54,10,TINT);rect(x+13,rowY+17,7,7,4,service.isRecording()?DANGER:ACCENT);
                text(fit(preparing?"Preparing video encoder…":service.isRecording()?"Recording · "+time(service.elapsedMillis()):"Saving captured frames…",12,(int)w-45),x+30,rowY+11,12,TEXT);
                String detail=service.encoderDescription()+(preparing?"":" · "+service.droppedFrames()+" dropped");
                text(fit(detail,10,(int)w-26),x+13,rowY+34,10,MUTED);
                hit("capture-status",new UiRect(x,rowY,w,54),detail,()->{},false);rowY+=banner;}
            if(entries.isEmpty()){rect(x,rowY,w,220,12,RAISED);icon("record",x+w/2-17,rowY+22,34,QUIET);
                String empty=state.busy?"Loading recordings…":state.query.isBlank()&&state.filter==RecordingState.Filter.ALL?"Your next highlight starts here.":"No matching recordings";
                centered(fit(empty,18,(int)w-24),x+12,rowY+78,w-24,28,18,TEXT);
                centered(fit("Record, preview, cut and export locally.",11,(int)w-24),x+12,rowY+117,w-24,30,11,MUTED);
                if(state.filter!=RecordingState.Filter.ALL||!state.query.isBlank())button("clear-search",x+w/2-64,rowY+166,128,32,"Clear filters",false,true,()->{state.query="";search.setText("");state.filter=RecordingState.Filter.ALL;state.scroll=0;});
                else button("open-folder",x+w/2-65,rowY+166,130,32,"Open folder",false,!state.busy,actions::openFolder);
            }else for(RecordingEntry entry:entries){if(rowY+rowHeight-12>=y&&rowY<y+h)paintRecording(entry,x,rowY,w);rowY+=rowHeight;}
            clip=null;
        }scrollbar(x+w-3,y,h,contentHeight,state.scroll);
    }
    private void paintRecording(RecordingEntry entry,float x,float y,float w){boolean stacked=w<390,narrow=w<540;float rowH=stacked?172:112,thumbW=stacked?98:narrow?106:154,thumbH=stacked?55:narrow?68:86;
        rect(x,y,w,rowH,10,over(new UiRect(x,y,w,rowH))?HOVER:RAISED);
        rect(x+12,y+12,thumbW,thumbH,7,MEDIA);images.draw(entry,0,true,true,x+12,y+12,thumbW,thumbH,7);
        rect(x+thumbW-36,y+thumbH-6,44,17,4,MEDIA_SHADE);text(time(entry.durationMillis()),x+thumbW-30,y+thumbH-4,9,MEDIA_INK);
        if(stacked){
            text(fit(entry.name(),16,(int)w-24),x+12,y+77,16,TEXT);
            text(fit(entry.server(),10,(int)w-24),x+12,y+101,10,MUTED);
            text(fit(DATE.format(Instant.ofEpochMilli(entry.createdAt())),9,(int)w-24),x+12,y+120,9,QUIET);
            float actionGap=4,actionWidth=(w-24-actionGap*3)/4,actionX=x+12;
            button("open-"+entry.id(),actionX,y+141,actionWidth,25,"Edit",true,!state.busy,()->actions.open(entry));
            textButton("rename-"+entry.id(),actionX+actionWidth+actionGap,y+140,actionWidth,28,"Rename",()->actions.rename(entry));
            textButton("export-"+entry.id(),actionX+2*(actionWidth+actionGap),y+140,actionWidth,28,"Export",()->{actions.open(entry);actions.settings();});
            button("delete-"+entry.id(),actionX+3*(actionWidth+actionGap),y+140,actionWidth,28,"Delete",false,!state.busy&&service.canDeleteRecordings(),()->actions.delete(entry));
            if(!entry.kills().isEmpty()){icon("kill",x+125,y+25,13,ACCENT);text(entry.kills().size()+" kills",x+146,y+25,10,MUTED);}return;
        }
        float cx=x+thumbW+26,copyW=w-thumbW-42;
        text(fit(entry.name(),16,(int)copyW-140),cx,y+14,16,TEXT);
        text(fit(entry.server(),10,(int)copyW-8),cx,y+40,10,MUTED);
        text(fit(DATE.format(Instant.ofEpochMilli(entry.createdAt())),9,(int)copyW-8),cx,y+59,9,QUIET);
        button("open-"+entry.id(),cx,y+79,narrow?70:108,25,narrow?"Edit":"Preview & edit",true,!state.busy,()->actions.open(entry));
        textButton("export-"+entry.id(),cx+(narrow?78:116),y+78,62,28,"Export",()->{actions.open(entry);actions.settings();});
        if(copyW>300){icon("kill",cx+198,y+86,11,ACCENT);text(entry.kills().size()+" kills",cx+217,y+85,10,MUTED);}
        textButton("rename-"+entry.id(),x+w-142,y+9,63,28,"Rename",()->actions.rename(entry));
        button("delete-"+entry.id(),x+w-74,y+9,62,28,"Delete",false,!state.busy&&service.canDeleteRecordings(),()->actions.delete(entry));
    }
    private void paintCaptureSettings(){float x=layout.contentX(),w=layout.contentWidth(),y=headerLine()+14,h=Math.max(1,heightA-y-16);
        boolean wide=w>=360,enabled=!state.busy&&service.canChangePreferences();
        int bitrateColumns=w>=396?3:w>=262?2:1,bitrateRows=6/bitrateColumns;
        contentHeight=(wide?810:842)+bitrateRows*34;state.scroll=StoreLayout.clampScroll(state.scroll,contentHeight,h);
        UiRect bounds=new UiRect(x,y,w,h);settingsClip=bounds;scrollRect=bounds;scrollViewport=h;
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){
            UiDrawContext.current().pushClip(bounds);clip=bounds;float sy=y-state.scroll;
            CaptureOptions current=service.captureOptions();
            setting(x,sy,w,"Capture resolution","Native aspect ratio, up to this size",current.width()+" × "+current.height());
            String[] labels={"720p","1080p","1440p","4K"};int[] widths={1280,1920,2560,3840},heights={720,1080,1440,2160};
            float bw=Math.min(74,(w-18)/4);
            for(int i=0;i<labels.length;i++){int n=i;captureOption("capture-resolution-"+heights[i],x+i*(bw+6),sy+48,bw,labels[i],current.height()==heights[i],enabled,()->{
                CaptureOptions before=service.captureOptions();changeCapture(new CaptureOptions(widths[n],heights[n],before.fps(),before.bitrateKbps()));});}
            sy+=98;setting(x,sy,w,"Capture frame rate","Frames captured per second",current.fps()+" FPS");
            int[] rates={30,60,120,144,165,200};int columns=wide?6:3;float step=wide?Math.min(58,(w-30)/6):Math.min(56,(w-12)/3);
            for(int i=0;i<rates.length;i++){int rate=rates[i];captureOption("capture-fps-"+rate,x+(i%columns)*(step+6),sy+48+(i/columns)*34,step,Integer.toString(rate),current.fps()==rate,enabled,()->{
                CaptureOptions before=service.captureOptions();changeCapture(new CaptureOptions(before.width(),before.height(),rate,before.bitrateKbps()));});}
            sy+=wide?100:132;setting(x,sy,w,"Video bitrate","Target per video track; 1000 Kbps = 1 Mbps",current.bitrateKbps()==0?"Auto quality":current.bitrateKbps()+" Kbps / track");
            int[] bitrates={0,8000,16000,32000,50000,100000};
            float rateWidth=(w-(bitrateColumns-1)*6)/bitrateColumns;
            for(int i=0;i<bitrates.length;i++){int rate=bitrates[i];captureOption("capture-bitrate-"+rate,x+(i%bitrateColumns)*(rateWidth+6),sy+48+(i/bitrateColumns)*34,rateWidth,rate==0?"Auto":rate+" Kbps",current.bitrateKbps()==rate,enabled,()->{
                CaptureOptions before=service.captureOptions();changeCapture(new CaptureOptions(before.width(),before.height(),before.fps(),rate));});}
            float customY=sy+48+bitrateRows*34+2;put(bitrateField,(int)x+7,(int)customY,(int)Math.max(40,w-97),30);paintField(bitrateField,enabled);
            button("capture-bitrate-apply",x+w-76,customY,76,30,"Apply",false,enabled,()->actions.bitrate(bitrateField.getText()));
            sy=customY+56;int key=service.preferences().toggleKey();String keyName=key<0?"Unbound":com.mentalfrostbyte.jello.util.game.render.RenderUtil.getKeyName(key);
            setting(x,sy,w,"Start / Stop shortcut","Only active in-game while no menu is open",bindingKey?"Press a key…":keyName);
            button("capture-bind-key",x,sy+48,Math.min(w-66,180),28,bindingKey?"Press key · Esc cancels":"Bind shortcut",bindingKey,enabled,this::bindKey);
            button("capture-clear-key",x+w-60,sy+48,60,28,"Clear",false,enabled,()->{bindingKey=false;actions.recordingKey(-1);});
            sy+=98;setting(x,sy,w,"Save directory","New recordings and exports use this library",service.preferences().saveDirectory().isEmpty()?"Default folder":"Custom folder");
            put(directoryField,(int)x+7,(int)sy+47,(int)Math.max(1,w-14),32);paintField(directoryField,enabled);
            float gap=6,actionWidth=(w-gap*2)/3;
            button("capture-save-directory",x,sy+91,actionWidth,30,state.busy?"Saving…":"Save folder",true,enabled,()->actions.saveDirectory(directoryField.getText()));
            button("capture-default-directory",x+actionWidth+gap,sy+91,actionWidth,30,"Use default",false,enabled,()->actions.saveDirectory(""));
            button("capture-open-directory",x+(actionWidth+gap)*2,sy+91,actionWidth,30,"Open folder",false,!state.busy,actions::openFolder);
            text(fit(service.directory().toString(),10,(int)w-8),x+4,sy+134,10,MUTED);
            hit("capture-directory-path",new UiRect(x,sy+130,w,20),service.directory().toString(),()->{},true);
            text(fit("Existing recordings stay in their original folder.",10,(int)w-8),x+4,sy+156,10,QUIET);
            sy+=182;setting(x,sy,w,"Recording encoder","Automatically chooses an available encoder",service.encoderPreparing()?"Preparing…":"Auto hardware");
            text(fit(service.encoderDescription(),11,(int)w-8),x+4,sy+52,11,ACCENT);
            hit("encoder-status",new UiRect(x,sy+45,w,30),service.encoderDescription(),()->{},true);
            sy+=98;text(fit("Settings are saved automatically. Folder changes use Save folder.",10,(int)w-8),x+4,sy+4,10,MUTED);
            text(fit("Small windows keep native resolution. No audio is recorded.",10,(int)w-8),x+4,sy+27,10,QUIET);
            text(fit("JPEG fallback uses fixed quality; video bitrate needs FFmpeg.",10,(int)w-8),x+4,sy+50,10,QUIET);
            button("capture-done",x,sy+82,Math.min(w,180),34,"Done",true,!state.busy,actions::back);clip=null;
        }scrollbar(x+w-3,y,h,contentHeight,state.scroll);
    }
    private void captureOption(String id,float x,float y,float w,String label,boolean selected,boolean enabled,Runnable action){
        button(id,x,y,w,25,(selected?"● ":"○ ")+label,false,enabled,action);
    }
    private void paintField(TextField field,boolean enabled){
        rect(field.xA-7,field.yA,field.widthA+14,field.heightA,7,enabled?FIELD:RAISED);
        UiPrimitives.stroke(field.xA-7,field.yA,field.widthA+14,field.heightA,7,1,field.isFocused()?ACCENT:BORDER);
        hit(field.getName()+"-input",new UiRect(field.xA-7,field.yA,field.widthA+14,field.heightA),"Edit "+(field==directoryField?"save directory":"video bitrate"),()->{clearFocus();field.setFocused(true);field.method13148();},enabled);
    }
    private void paintSettings(){if(state.selected==null||state.timeline==null)return;float x=layout.contentX(),w=layout.contentWidth(),top=headerLine()+12;
        rect(x,top,w,67,10,RAISED);icon("record",x+14,top+20,23,ACCENT);
        text(fit(state.selected.name(),16,(int)w-72),x+49,top+12,16,TEXT);
        text(fit("Choose the output for this clip",10,(int)w-62),x+49,top+40,10,MUTED);
        float y=top+81,h=Math.max(1,heightA-y-16);contentHeight=556;state.scroll=StoreLayout.clampScroll(state.scroll,contentHeight,h);
        UiRect bounds=new UiRect(x,y,w,h);scrollRect=bounds;scrollViewport=h;try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){
            UiDrawContext.current().pushClip(bounds);clip=bounds;float sy=y-state.scroll;
            setting(x,sy,w,"Resolution","Keep source aspect ratio",state.exportWidth+" × "+state.exportHeight);
            float bx=x+w-191,by=sy+48;
            option("res-source",bx,by,66,"Source",state.exportWidth==state.selected.width()&&state.exportHeight==state.selected.height(),()->resolution(state.selected.height()));
            option("res-720",bx+72,by,56,"720p",state.exportHeight==720,()->resolution(720));
            option("res-480",bx+134,by,56,"480p",state.exportHeight==480,()->resolution(480));
            sy+=92;setting(x,sy,w,"Frame rate","Output frames per second",state.exportFps+" FPS");
            float fw=Math.min(190,w*.6F),fx=x+w-fw-12,fy=sy+58;
            rect(fx,fy,fw,3,2,BORDER);float f=Math.max(0,Math.min(1,(state.exportFps-1F)/Math.max(1,CaptureOptions.MAX_FPS-1F)));
            rect(fx,fy,fw*f,3,2,ACCENT);rect(fx+fw*f-5,fy-4,11,11,6,ACCENT);fpsRect=new UiRect(fx-7,fy-10,fw+14,24);
            hit("fps-slider",fpsRect,"Frame rate: use mouse or arrow keys",()->{},true);
            sy+=92;setting(x,sy,w,"Include Sigma HUD / GUI","Export the captured overlays",state.includeHud?"Included":"Clean footage");
            toggle("include-hud",x+w-45,sy+48,state.includeHud,state.selected.hasHud(),()->state.includeHud=!state.includeHud);
            sy+=92;setting(x,sy,w,"Clip range","In / Out and cuts are applied on export",time(state.timeline.inMillis())+" — "+time(state.timeline.outMillis()));
            text(fit("Clip "+time(state.timeline.outputDurationMillis())+" · "+speedLabel()+" · "+state.timeline.removedRanges().size()+" cuts",11,(int)w-8),x+4,sy+52,11,ACCENT);
            sy+=92;setting(x,sy,w,"Format","H.264 video · No audio track","Auto MP4 / AVI");
            text(fit("Saved to recordings / exports",10,(int)w-8),x+4,sy+52,10,QUIET);
            sy+=92;text(fit("Source "+state.selected.width()+" × "+state.selected.height()+" · "+state.selected.fps()+" FPS",11,(int)w-8),x+4,sy+4,11,MUTED);
            text(fit("Source kept. Existing exports are never replaced.",10,(int)w-8),x+4,sy+32,10,QUIET);
            textButton("settings-edit",x,sy+64,154,32,"← Continue editing",actions::back);clip=null;
        }scrollbar(x+w-3,y,h,contentHeight,state.scroll);
    }
    private void resolution(int maxHeight){int h=Math.min(state.selected.height(),maxHeight);state.exportHeight=Math.max(2,h/2*2);state.exportWidth=Math.max(2,(int)Math.round(state.selected.width()*(double)state.exportHeight/state.selected.height())/2*2);}
    private void setting(float x,float y,float w,String label,String detail,String value){rect(x,y+83,w,1,0,BORDER);
        float valueWidth=w<420?0:Math.min(w*.45F,ClientAppChrome.width(value,11)+12);
        text(fit(label,14,(int)(w<420?w-8:w-valueWidth-20)),x+4,y+6,14,TEXT);
        if(w<420)text(fit(value,11,(int)w-8),x+4,y+28,11,MUTED);
        else {text(fit(detail,9,(int)w-16),x+4,y+31,9,QUIET);
            text(fit(value,11,(int)valueWidth-8),x+w-valueWidth,y+8,11,MUTED);}}
    private void paintExport(){if(state.selected==null||state.job==null)return;float x=layout.contentX(),w=layout.contentWidth(),top=headerLine()+12,h=Math.max(1,heightA-top-16);ExportJob job=state.job;
        float ph=Math.max(80,Math.min(w*9/16,Math.max(80,heightA-352))),pw=Math.min(w,ph*16/9),px=x+(w-pw)/2;
        contentHeight=ph+246;state.scroll=StoreLayout.clampScroll(state.scroll,contentHeight,h);UiRect bounds=new UiRect(x,top,w,h);scrollRect=bounds;scrollViewport=h;
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){
            UiDrawContext.current().pushClip(bounds);clip=bounds;float py=top-state.scroll;
            previewRect=new UiRect(px,py,pw,ph);rect(px,py,pw,ph,10,MEDIA);long at=state.timeline.sourceTimeAt(Math.round(job.progress()*state.timeline.outputDurationMillis()));
            if(!images.draw(state.selected,at,state.includeHud,false,px,py,pw,ph,10))centered(fit("Loading recorded frame…",11,(int)pw-20),px+10,py,pw-20,ph,11,MEDIA_INK);
            float y=py+ph+14;rect(x,y,w,62,10,RAISED);icon("record",x+14,y+20,22,ACCENT);
            text(fit(state.selected.server(),14,(int)w-68),x+48,y+12,14,TEXT);
            text(fit(state.exportWidth+" × "+state.exportHeight+" · "+state.exportFps+" FPS · "+(state.includeHud?"With HUD / GUI":"Clean footage"),10,(int)w-60),x+48,y+37,10,MUTED);
            y+=82;String label=switch(job.state()){case COMPLETED->"Export complete";case CANCELLED->"Export cancelled";case FAILED->"Export failed";case QUEUED->"Preparing export…";default->"Exporting";};
            text(fit(label,14,(int)w-54),x,y,14,TEXT);String percent=Math.round(job.progress()*100)+"%";text(percent,x+w-ClientAppChrome.width(percent,13),y,13,TEXT);
            float fill=(float)Math.max(0,Math.min(1,job.progress()));rect(x,y+31,w,4,2,BORDER);rect(x,y+31,w*fill,4,2,ACCENT);
            if(fill>0)rect(x+w*fill-4,y+29,8,8,4,ACCENT);
            String eta=job.framesDone()>0&&job.progress()>0?time((long)(job.elapsedMillis()*(1-job.progress())/job.progress())):"Calculating…";
            String details=job.state()==ExportJob.State.COMPLETED?job.output().getFileName().toString():job.state()==ExportJob.State.FAILED?job.error():job.state()==ExportJob.State.CANCELLED?"Unfinished output removed. Your source is kept.":"Frame "+job.framesDone()+" of "+job.totalFrames()+" · "+time(job.elapsedMillis())+" elapsed · "+eta+" left";
            text(fit(details,11,(int)w),x,y+54,11,MUTED);
            if(job.isDone()){if(job.state()==ExportJob.State.COMPLETED)button("show-export",x,y+86,Math.min(w,154),34,"Open export folder",true,true,actions::openExport);
                else button("retry-export",x,y+86,Math.min(w,154),34,"Back to settings",true,true,()->{state.page=RecordingState.Page.SETTINGS;state.scroll=0;});}
            clip=null;
        }scrollbar(x+w-3,top,h,contentHeight,state.scroll);
    }
    private void paintEditor(){if(state.selected==null||state.timeline==null)return;
        float x=layout.contentX(),w=layout.contentWidth(),y=headerLine()+12,h=Math.max(1,heightA-y-16);
        boolean sideKills=state.showKills&&w>=540;float killW=160,previewW=w-(sideKills&&!state.hiddenUi?killW+12:0);
        float toolH=w<360?286:190;
        float previewH=state.hiddenUi?Math.max(100,h):Math.max(100,Math.min(previewW*9/16,h-toolH-12));
        contentHeight=state.hiddenUi?previewH:previewH+12+toolH+(state.showKills&&!sideKills?128:0);
        state.scroll=StoreLayout.clampScroll(state.scroll,contentHeight,h);
        UiRect bounds=new UiRect(x,y,w,h);scrollRect=bounds;scrollViewport=h;
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){
            UiDrawContext.current().pushClip(bounds);clip=bounds;float sy=y-state.scroll;
            previewRect=new UiRect(x,sy,previewW,previewH);rect(x,sy,previewW,previewH,10,MEDIA);
            boolean ready=images.draw(state.selected,state.timeline.playheadMillis(),state.includeHud,false,x,sy,previewW,previewH,10);
            if(!ready)centered(fit(images.error().isEmpty()?"Loading recorded footage…":images.error(),12,(int)previewW-24),x+12,sy,previewW-24,previewH,12,MEDIA_INK);
            rect(x+8,sy+8,Math.max(1,Math.min(previewW-16,ClientAppChrome.width(state.selected.name(),11)+20)),26,6,MEDIA_SHADE);
            text(fit(state.selected.name(),11,(int)previewW-36),x+18,sy+14,11,MEDIA_INK);
            if(!state.hiddenUi){
                if(sideKills)paintKills(x+previewW+12,sy,killW,previewH);
                float toolsY=sy+previewH+12;paintEditorTools(x,toolsY,w,toolH);
                if(state.showKills&&!sideKills)paintKills(x,toolsY+toolH+12,w,116);
            }
            clip=null;
        }scrollbar(x+w-3,y,h,contentHeight,state.scroll);
    }
    private void paintEditorTools(float x,float y,float w,float h){boolean narrow=w<360;
        rect(x,y,w,h,10,RAISED);
        text(time(state.timeline.playheadMillis())+" / "+time(state.selected.durationMillis()),x+12,y+13,11,TEXT);
        if(!narrow)text(fit("Clip "+time(state.timeline.outputDurationMillis()),10,100),x+w-112,y+14,10,MUTED);
        float center=x+w/2,playY=y+(narrow?34:6);
        iconButton("previous-kill",center-55,playY+5,28,"back","Previous kill",()->actions.jumpKill(-1),!state.selected.kills().isEmpty());
        iconButton("play",center-20,playY,40,state.playing?"pause":"play",state.playing?"Pause · Space":"Play · Space",actions::play,true);
        iconButton("next-kill",center+27,playY+5,28,"play","Next kill",()->actions.jumpKill(1),!state.selected.kills().isEmpty());
        String[] labels={"In · I","Out · O","Split · S","Cut","Undo","Reset"};Runnable[] callbacks={actions::setIn,actions::setOut,actions::split,actions::cut,actions::undo,actions::reset};
        float editY=y+(narrow?80:52),bw=narrow?(w-36)/3:(w-49)/6;
        for(int i=0;i<labels.length;i++){float bx=x+12+(narrow?i%3:i)*(bw+5),by=editY+(narrow?i/3*33:0);
            button("edit-"+i,bx,by,bw,28,labels[i],false,i!=4||!state.undo.isEmpty(),callbacks[i]);}
        float optionsY=y+(narrow?148:90),optionW=narrow?(w-36)/3:Math.min(102,(w-128)/3),optionX=x+12;
        speedButtonRect=new UiRect(optionX,optionsY,optionW,28);
        button("speed",optionX,optionsY,optionW,28,"Speed "+speedLabel()+" ▾",false,true,()->{state.menu="speed";keyboard=-1;});
        button("kills",optionX+optionW+6,optionsY,optionW,28,"Kills "+(state.showKills?"●":"○"),false,true,()->state.showKills=!state.showKills);
        button("hud",optionX+(optionW+6)*2,optionsY,optionW,28,"HUD "+(state.includeHud?"●":"○"),false,state.selected.hasHud(),()->state.includeHud=!state.includeHud);
        button("editor-export",narrow?x+12:x+w-102,narrow?y+184:optionsY,narrow?w-24:90,28,narrow?"Export video ↑":"Export ↑",true,state.timeline.outputDurationMillis()>0,actions::settings);
        paintTimeline(x+12,y+(narrow?228:132),w-24);
    }
    private void paintKills(float x,float y,float w,float h){
        UiRect previous=clip;UiRect card=new UiRect(x,y,w,h);killsRect=scrollRect==null?card:card.intersect(scrollRect);
        rect(x,y,w,h,10,RAISED);icon("kill",x+12,y+14,13,ACCENT);
        text("Kills",x+34,y+12,14,TEXT);text(state.selected.kills().size()+"",x+w-27,y+14,11,QUIET);
        if(state.selected.kills().isEmpty()){text(fit("No confirmed player kills",10,(int)w-24),x+12,y+58,10,MUTED);return;}
        UiRect bounds=new UiRect(x+5,y+43,w-10,Math.max(1,h-49));killViewport=(float)bounds.height();state.killScroll=StoreLayout.clampScroll(state.killScroll,state.selected.kills().size()*39F,killViewport);
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){
            UiDrawContext.current().pushClip(bounds);clip=previous==null?bounds:bounds.intersect(previous);float cy=y+44-state.killScroll;
            for(long marker:state.selected.kills()){if(cy+38>y+43&&cy<y+h){long at=marker;UiRect box=new UiRect(x+7,cy,w-14,36);
                    if(over(box))rect(x+7,cy,w-14,36,6,FIELD);text(time(marker),x+14,cy+10,11,ACCENT);
                    String victim=state.selected.killNames().getOrDefault(marker,"Player kill");text(fit(victim,11,(int)w-85),x+71,cy+10,11,TEXT);
                    hit("kill-"+marker,box,"Seek to "+victim+" at "+time(marker),()->{state.playing=false;actions.seek(at);},true);}cy+=39;}
            clip=previous;
        }
    }
    private void paintTimeline(float x,float y,float w){long duration=Math.max(1,state.selected.durationMillis());
        timelineRect=new UiRect(x,y,w,29);rect(x,y,w,27,5,FIELD);
        int ticks=w<300?4:w<480?6:10;
        for(int i=0;i<=ticks;i++){float tx=x+w*i/ticks;rect(tx,y+28,1,5,0,BORDER);if(i<ticks)text(time(duration*i/ticks),tx,y+36,8,QUIET);}
        float in=x+w*state.timeline.inMillis()/duration,out=x+w*state.timeline.outMillis()/duration;
        rect(in,y,Math.max(1,out-in),27,4,TINT);rect(in,y+21,Math.max(1,out-in),6,2,ACCENT);
        for(ClipTimeline.Range range:state.timeline.removedRanges()){float start=x+w*range.startMillis()/duration,end=x+w*range.endMillis()/duration;
            rect(start,y+1,Math.max(1,end-start),19,2,0xFFFFE2E9);}
        for(long boundary:state.splits){float sx=x+w*boundary/duration;rect(sx,y+2,1,20,0,MUTED);}
        if(state.showKills)for(long marker:state.selected.kills()){float kx=x+w*marker/duration;rect(kx-3,y+3,6,6,3,ACCENT);hit("marker-"+marker,new UiRect(kx-6,y-10,12,14),"Kill at "+time(marker),()->{state.playing=false;actions.seek(marker);},true);}
        rect(in-3,y-1,6,29,3,ACCENT);rect(out-3,y-1,6,29,3,ACCENT);
        float head=x+w*state.timeline.playheadMillis()/duration;rect(head,y-5,1.5F,37,0,TEXT);rect(head-4,y-7,9,5,2,TEXT);
    }
    private void paintDialog(){int dw=dialogWidth(),dh=dialogHeight();float x=(widthA-dw)/2F,y=(heightA-dh)/2F;
        rect(x,y,dw,dh,14,PANEL);UiPrimitives.stroke(x,y,dw,dh,14,1,BORDER);
        text(fit(state.renameDialog?"Rename recording":state.dialogTitle,dh<220?18:21,dw-50),x+25,y+(dh<220?17:25),dh<220?18:21,TEXT);
        if(state.renameDialog){if(dh>=220)text(fit("A local name. The video stays intact.",11,dw-50),x+25,y+61,11,MUTED);
            rect(nameField.xA-7,nameField.yA,nameField.widthA+14,nameField.heightA,7,FIELD);UiPrimitives.stroke(nameField.xA-7,nameField.yA,nameField.widthA+14,nameField.heightA,7,1,nameField.isFocused()?ACCENT:BORDER);
            if(dh>=220)text(fit("Use 1–80 characters, without path symbols.",10,dw-50),x+25,y+145,10,QUIET);
        }else {try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){UiDrawContext.current().pushClip(new UiRect(x+25,y+53,dw-50,Math.max(1,dh-119)));wrap(state.dialogBody,x+25,y+(dh<220?53:70),dw-50,12,MUTED);}}
        float cancelW=dw<340?70:92,confirmW=Math.min(152,dw-cancelW-62);
        button("dialog-cancel",x+25,y+dh-52,cancelW,32,"Cancel",false,!state.busy,()->{state.closeDialog();clearFocus();});
        button("dialog-confirm",x+dw-confirmW-25,y+dh-52,confirmW,32,state.busy?"Saving…":state.renameDialog?"Save name":state.confirmLabel,true,!state.busy&&(!state.renameDialog||!nameField.getText().isBlank()),()->{if(state.renameDialog)actions.saveRename(nameField.getText());else actions.executeConfirmation();});
    }
    private void paintStatus(){if(state.status.isBlank()||System.currentTimeMillis()>state.statusUntil&&!state.busy)return;int max=Math.max(100,Math.min(620,layout.contentWidth()));
        String message=fit(state.status,11,max-30);int w=Math.min(max,ClientAppChrome.width(message,11)+30);float x=layout.contentX()+(layout.contentWidth()-w)/2F,y=heightA-62;
        rect(x,y,w,38,9,TINT);UiPrimitives.stroke(x,y,w,38,9,1,state.statusError?DANGER:BORDER);text(message,x+15,y+11,11,state.statusError?DANGER:TEXT);}
    private void paintTooltip(){Hit hover=at(mx,my);String label=hover==null?"":hover.label;
        if(!label.equals(tooltip)){tooltip=label;tooltipSince=System.currentTimeMillis();}
        if(label.length()<18||System.currentTimeMillis()-tooltipSince<850||state.modal())return;
        int w=Math.min(widthA-32,ClientAppChrome.width(label,10)+22);float x=(float)Math.max(10,Math.min(widthA-w-10,mx+12)),y=(float)Math.min(heightA-34,my+22);
        rect(x,y,w,27,7,HOVER);text(fit(label,10,w-20),x+10,y+8,10,TEXT);}
    private void scrollbar(float x,float y,float h,float total,float scroll){if(total<=h||h<=0)return;float thumb=Math.max(12,h*h/total);thumb=Math.min(h,thumb);rect(x,y+(h-thumb)*scroll/(total-h),3,thumb,2,MUTED);}
    private void button(String id,float x,float y,float w,float h,String label,boolean primary,boolean enabled,Runnable action){UiRect box=new UiRect(x,y,w,h);float hover=motion.value("button/"+id,enabled&&over(box));
        int fill=primary?ClientUiMotion.color(ACCENT,ACCENT_HOVER,hover):ClientUiMotion.color(FIELD,HOVER,hover);rect(x,y,w,h,primary?h/2:7,enabled?fill:FIELD);
        centered(fit(label,11,(int)w-12),x,y,w,h,11,enabled?(primary?INK:TEXT):QUIET);hit(id,box,label,action,enabled);}
    private void outline(String id,float x,float y,float w,float h,String label,int color,Runnable action){UiRect box=new UiRect(x,y,w,h);if(over(box))rect(x,y,w,h,h/2,FIELD);
        UiPrimitives.stroke(x,y,w,h,h/2,1,color);centered(fit(label,10,(int)w-12),x,y,w,h,10,color);hit(id,box,label,action,true);}
    private void iconButton(String id,float x,float y,float size,String type,String label,Runnable action,boolean enabled){UiRect box=new UiRect(x,y,size,size);
        rect(x,y,size,size,size/2,ClientUiMotion.color(FIELD,HOVER,motion.value("icon/"+id,over(box)&&enabled)));icon(type,x+(size-16)/2,y+(size-16)/2,16,enabled?TEXT:QUIET);hit(id,box,label,action,enabled);}
    private void textButton(String id,float x,float y,float w,float h,String label,Runnable action){UiRect box=new UiRect(x,y,w,h);centered(fit(label,10,(int)w-8),x,y,w,h,10,over(box)?TEXT:MUTED);hit(id,box,label,action,true);}
    private void pill(String id,float x,float y,float w,String label,boolean selected,Runnable action){UiRect box=new UiRect(x,y,w,26);rect(x,y,w,26,13,selected?TINT:over(box)?FIELD:0);centered(fit(label,10,(int)w-10),x,y,w,26,10,selected?ACCENT:MUTED);hit(id,box,label,action,true);}
    private void option(String id,float x,float y,float w,String label,boolean selected,Runnable action){textButton(id,x,y,w,25,(selected?"● ":"○ ")+label,action);}
    private void toggle(String id,float x,float y,boolean selected,boolean enabled,Runnable action){float p=motion.value("toggle/"+id,selected&&enabled);rect(x,y,34,19,10,ClientUiMotion.color(BORDER,ACCENT,p));rect(x+3+15*p,y+3,13,13,7,INK);hit(id,new UiRect(x-8,y-5,50,29),enabled?"Include captured HUD and GUI":"No overlay track in this recording",action,enabled);}
    private void hit(String id,UiRect box,String label,Runnable action,boolean enabled){UiRect bounds=box.intersect(new UiRect(0,0,widthA,heightA));if(clip!=null)bounds=bounds.intersect(clip);if(!bounds.isEmpty())hits.add(new Hit(id,bounds,label,action,enabled));}
    private boolean over(UiRect box){return box.contains(mx,my)&&(clip==null||clip.contains(mx,my));}
    private Hit at(double x,double y){for(int i=hits.size()-1;i>=0;i--)if(hits.get(i).box.contains(x,y))return hits.get(i);return null;}
    private String speedLabel(){return String.format(java.util.Locale.ROOT,"%sx",state.timeline==null?"1":state.timeline.speed()==(int)state.timeline.speed()?Integer.toString((int)state.timeline.speed()):Double.toString(state.timeline.speed()));}
    private void paintSpeedMenu(){if(!editor()||speedButtonRect==null){state.menu="";return;}
        float row=Math.min(30,(heightA-28)/7F),menuH=row*7+8,x=(float)Math.min(widthA-124,speedButtonRect.x()),y=(float)Math.max(10,Math.min(heightA-menuH-10,speedButtonRect.y()-menuH-6));
        rect(x,y,116,menuH,10,PANEL);UiPrimitives.stroke(x,y,116,menuH,10,1,BORDER);
        double[] speeds={.25,.5,.75,1,1.5,2,4};
        for(int i=0;i<speeds.length;i++){double speed=speeds[i];float sy=y+4+i*row;UiRect box=new UiRect(x+4,sy,108,row);
            boolean selected=Math.abs(state.timeline.speed()-speed)<.001;if(over(box))rect(x+4,sy,108,row,6,FIELD);
            text((selected?"●  ":"    ")+speed+"x",x+12,sy+(row-ClientAppChrome.height(11))/2,11,selected?ACCENT:TEXT);
            hit("speed-item-"+i,box,"Playback speed "+speed+"x",()->{actions.speed(speed);state.menu="";keyboard=-1;},true);}
    }
    static String time(long millis){long s=Math.max(0,millis)/1000;return s>=3600?String.format(java.util.Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60):String.format(java.util.Locale.ROOT,"%d:%02d",s/60,s%60);}
    private static void wrap(String value,float x,float y,int width,int size,int color){StringBuilder line=new StringBuilder();int row=0;
        for(String word:value.split(" ")){if(ClientAppChrome.width(line+word,size)>width&&line.length()>0){text(line.toString(),x,y+row*(size+8),size,color);line.setLength(0);row++;}line.append(word).append(' ');}text(line.toString(),x,y+row*(size+8),size,color);}

    @Override public boolean onClick(int x,int y,int button){keyboard=-1;var p=screenToLocal(x,y);mx=p.x();my=p.y();if(button!=0)return true;
        if(state.renameDialog&&nameField.method13114(x,y)){nameField.onClick(x,y,button);return true;}
        if(state.modal()){pressed=at(mx,my);return true;}
        bindingKey=false;
        if(state.page==RecordingState.Page.CAPTURE&&settingsClip!=null&&settingsClip.contains(mx,my)&&!state.busy&&service.canChangePreferences()){
            for(TextField field:List.of(directoryField,bitrateField))if(field.method13114(x,y)){clearFocus();field.setFocused(true);field.onClick(x,y,button);return true;}
        }
        directoryField.setFocused(false);bitrateField.setFocused(false);
        if(!state.menu.isEmpty()){pressed=at(mx,my);if(pressed==null){state.menu="";keyboard=-1;}return true;}
        if(search.isSelfVisible()&&search.method13114(x,y)){search.setFocused(true);search.onClick(x,y,button);return true;}
        search.setFocused(false);nameField.setFocused(false);
        if(editor()&&!state.hiddenUi&&timelineRect!=null&&scrollRect!=null&&scrollRect.contains(mx,my)&&new UiRect(timelineRect.x()-6,timelineRect.y()-6,timelineRect.width()+12,timelineRect.height()+12).contains(mx,my)){
            state.playing=false;double in=timelineRect.x()+timelineRect.width()*state.timeline.inMillis()/Math.max(1,state.selected.durationMillis()),out=timelineRect.x()+timelineRect.width()*state.timeline.outMillis()/Math.max(1,state.selected.durationMillis());
            if(Math.abs(mx-in)<=7){drag=Drag.IN;state.remember();}else if(Math.abs(mx-out)<=7){drag=Drag.OUT;state.remember();}else drag=Drag.SEEK;dragTo(mx);return true;}
        if(state.page==RecordingState.Page.SETTINGS&&fpsRect!=null&&scrollRect!=null&&scrollRect.contains(mx,my)&&fpsRect.contains(mx,my)){drag=Drag.FPS;dragTo(mx);return true;}
        pressed=at(mx,my);return true;}
    private void dragTo(double x){if(drag==Drag.FPS&&fpsRect!=null){double f=Math.max(0,Math.min(1,(x-fpsRect.x()-7)/(fpsRect.width()-14)));state.exportFps=Math.max(1,(int)Math.round(1+f*(CaptureOptions.MAX_FPS-1)));return;}
        if(timelineRect==null||state.timeline==null)return;long t=Math.round(Math.max(0,Math.min(1,(x-timelineRect.x())/timelineRect.width()))*state.selected.durationMillis());
        try{if(drag==Drag.IN)state.timeline.setInMillis(Math.min(t,state.timeline.outMillis()-Math.max(1,1000/state.selected.fps())));else if(drag==Drag.OUT)state.timeline.setOutMillis(Math.max(t,state.timeline.inMillis()+Math.max(1,1000/state.selected.fps())));else if(drag==Drag.SEEK)actions.seek(t);}catch(IllegalArgumentException ignored){}
    }
    @Override public void onClick2(int x,int y,int button){for(TextField field:List.of(search,nameField,directoryField,bitrateField))field.onClick2(x,y,button);var p=screenToLocal(x,y);
        if(drag!=Drag.NONE){dragTo(p.x());if(drag==Drag.IN||drag==Drag.OUT)actions.seek(state.timeline.playheadMillis());drag=Drag.NONE;pressed=null;return;}
        Hit release=at(p.x(),p.y());if(button==0&&pressed!=null&&release!=null&&release.id.equals(pressed.id)&&release.enabled){Runnable action=release.action;pressed=null;action.run();}else pressed=null;}
    @Override public void onScroll(float amount){if(state.modal()||!state.menu.isEmpty())return;
        if(editor()&&killsRect!=null&&killsRect.contains(mx,my)&&state.selected.kills().size()*39F>killViewport){state.killScroll=StoreLayout.clampScroll(state.killScroll-amount*35,state.selected.kills().size()*39F,killViewport);return;}
        if(scrollRect==null||!scrollRect.contains(mx,my))return;
        directoryField.setFocused(false);bitrateField.setFocused(false);bindingKey=false;
        state.scroll=StoreLayout.clampScroll(state.scroll-amount*46,contentHeight,scrollViewport);}
    @Override public void keyPressed(int key){
        if(bindingKey){
            if(key==GLFW.GLFW_KEY_ESCAPE){bindingKey=false;return;}
            if(key==GLFW.GLFW_KEY_BACKSPACE||key==GLFW.GLFW_KEY_DELETE){bindingKey=false;actions.recordingKey(-1);return;}
            if(key>=32&&key<=GLFW.GLFW_KEY_LAST){bindingKey=false;actions.recordingKey(key);}return;
        }
        if(state.page==RecordingState.Page.CAPTURE&&!state.modal())for(TextField field:List.of(directoryField,bitrateField))if(field.isFocused()){
            if(key==GLFW.GLFW_KEY_ESCAPE){field.setFocused(false);return;}
            if(key==GLFW.GLFW_KEY_TAB){field.setFocused(false);break;}
            if(!state.busy&&service.canChangePreferences()){
                if(key==GLFW.GLFW_KEY_ENTER){if(field==directoryField)actions.saveDirectory(field.getText());else actions.bitrate(field.getText());}
                else field.keyPressed(key);
            }return;
        }
        if(key==GLFW.GLFW_KEY_ESCAPE){if(!state.menu.isEmpty()){state.menu="";keyboard=-1;return;}actions.back();return;}
        if(!state.menu.isEmpty()&&(key==GLFW.GLFW_KEY_DOWN||key==GLFW.GLFW_KEY_UP)){if(!hits.isEmpty())keyboard=Math.floorMod(keyboard+(key==GLFW.GLFW_KEY_DOWN?1:-1),hits.size());return;}
        if(nameField.isFocused()&&state.renameDialog){if(key==GLFW.GLFW_KEY_ENTER&&!state.busy)actions.saveRename(nameField.getText());else nameField.keyPressed(key);return;}
        if(search.isFocused()){search.keyPressed(key);return;}
        if(key==GLFW.GLFW_KEY_TAB){int direction=1;try{long handle=Minecraft.getInstance().getMainWindow().getHandle();if(GLFW.glfwGetKey(handle,GLFW.GLFW_KEY_LEFT_SHIFT)==GLFW.GLFW_PRESS)direction=-1;}catch(Exception ignored){}
            if(!hits.isEmpty()){for(int i=0;i<hits.size();i++){keyboard=Math.floorMod(keyboard+direction,hits.size());if(hits.get(keyboard).enabled)break;}}return;}
        if((key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_SPACE)&&keyboard>=0&&keyboard<hits.size()){Hit h=hits.get(keyboard);if(h.enabled)h.action.run();return;}
        if(state.modal()||!state.menu.isEmpty())return;
        if(state.page==RecordingState.Page.LIST&&key==GLFW.GLFW_KEY_SLASH){search.setFocused(true);return;}
        if(editor()){switch(key){case GLFW.GLFW_KEY_SPACE->actions.play();case GLFW.GLFW_KEY_LEFT->actions.step(-1);case GLFW.GLFW_KEY_RIGHT->actions.step(1);
            case GLFW.GLFW_KEY_I->actions.setIn();case GLFW.GLFW_KEY_O->actions.setOut();case GLFW.GLFW_KEY_S->actions.split();case GLFW.GLFW_KEY_DELETE,GLFW.GLFW_KEY_X->actions.cut();
            case GLFW.GLFW_KEY_Z->actions.undo();case GLFW.GLFW_KEY_H->{state.hiddenUi=!state.hiddenUi;state.scroll=0;}case GLFW.GLFW_KEY_K->state.showKills=!state.showKills;default->{}}}
        else if(state.page==RecordingState.Page.SETTINGS&&keyboard>=0&&keyboard<hits.size()&&hits.get(keyboard).id.equals("fps-slider")&&(key==GLFW.GLFW_KEY_LEFT||key==GLFW.GLFW_KEY_RIGHT))
            state.exportFps=Math.max(1,Math.min(CaptureOptions.MAX_FPS,state.exportFps+(key==GLFW.GLFW_KEY_RIGHT?1:-1)));
    }
    private TextField focusedInput(){
        if(bindingKey)return null;
        if(nameField.isFocused()&&state.renameDialog)return nameField;
        if(search.isFocused()&&search.isSelfVisible())return search;
        if(state.page==RecordingState.Page.CAPTURE&&!state.modal()&&!state.busy&&service.canChangePreferences()){
            if(directoryField.isFocused())return directoryField;
            if(bitrateField.isFocused())return bitrateField;
        }
        return null;
    }
    @Override public void charTypedCodePoint(int point){TextField field=focusedInput();if(field!=null)field.charTypedCodePoint(point);}
    @Override public void charTyped(char value){TextField field=focusedInput();if(field!=null)field.charTyped(value);}
    @Override public boolean method13227(){return bindingKey||focusedInput()!=null;}
    @Override public void close(){images.close();}
}
