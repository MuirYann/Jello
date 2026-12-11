package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientUiMotion;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.TrueTypeFont;

import java.util.ArrayList;
import java.util.List;

import static com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCatalog.*;

/** Native Jello content surface. Paint and hit regions share window-local logical coordinates. */
public final class StoreCanvas extends CustomGuiScreen implements AutoCloseable {
    public interface Actions {
        void back(); void closeWindow(); void openChat(); void openRecording(); void refresh(); void openFolder();
        void activate(Item item); void saveCurrent(); void saveAs(String name); void export(Item item, boolean submit);
        void setVisuals(boolean value);
    }
    private record Hit(UiRect rect, String label, Runnable action, boolean enabled) { }
    private static final int PANEL=ClientAppChrome.PANEL,SIDEBAR=ClientAppChrome.SIDEBAR,
            RAISED=ClientAppChrome.RAISED,FIELD=ClientAppChrome.FIELD,HOVER=ClientAppChrome.HOVER,
            TEXT=ClientAppChrome.TEXT,MUTED=ClientAppChrome.MUTED,QUIET=ClientAppChrome.QUIET,
            ACCENT=ClientAppChrome.ACCENT,ACCENT_HOVER=ClientAppChrome.ACCENT_HOVER,
            TINT=ClientAppChrome.TINT,INK=ClientAppChrome.INK;
    private final StoreState state;
    private final Actions actions;
    private final StoreArtwork artwork=new StoreArtwork();
    private final ClientUiMotion motion=new ClientUiMotion();
    private final List<Hit> hits=new ArrayList<>();
    private final List<UiRect> hitClips=new ArrayList<>();
    private final TextField search,nameField;
    private StoreLayout layout;
    private double mouseX=-1,mouseY=-1;
    private float contentHeight,topWidth,trendingWidth,topY,trendingY;
    private int keyboardIndex=-1;
    private Hit pressed;
    private String hoverLabel="";
    private long hoverSince;
    private boolean deferredSearchFocus;
    private final TrueTypeFont brand=ResourceRegistry.JelloMediumFont40;
    private final TrueTypeFont title=ResourceRegistry.JelloMediumFont25;
    private final TrueTypeFont heading=ResourceRegistry.JelloMediumFont20;

    public StoreCanvas(CustomGuiScreen parent, StoreState state, Actions actions) {
        super(parent,"content-store-surface",0,0,1,1);
        this.state=state;this.actions=actions;setListening(false);
        ColorHelper colors=new ColorHelper(0,0,0,TEXT);
        search=new TextField(this,"store-search",0,0,100,32,colors,"","Search configs and themes…",ResourceRegistry.JelloLightFont18);
        search.setListening(false);search.setRoundedThingy(false);
        search.addChangeListener(field->{state.query=field.getText()==null?"":field.getText();state.scroll=0;keyboardIndex=-1;});
        nameField=new TextField(this,"store-create-name",0,0,100,36,colors,"","Collection name",ResourceRegistry.JelloLightFont18);
        nameField.setListening(false);nameField.setRoundedThingy(false);nameField.setSelfVisible(false);
        addToList(search);addToList(nameField);
    }

    public void layout(StoreLayout value) {
        layout=value;setXA(value.x());setYA(value.y());setWidthA(value.width());setHeightA(value.height());
        positionInputs();
    }

    public void syncSearch() { search.setText(state.query);search.callChangeListeners(); }
    public String collectionName() { return nameField.getText()==null?"":nameField.getText(); }
    public void clearCollectionName() { nameField.setText("");nameField.setFocused(false); }

    private boolean small() { return layout==null||widthA<350||heightA<240; }
    private void positionInputs() {
        if(layout==null)return;
        boolean browse=state.page==StoreState.Page.CONTENT&&state.tab!=Tab.CREATE&&state.modal==StoreState.Modal.NONE&&!small();
        search.setSelfVisible(browse);
        int w=layout.contentWidth(),searchWidth=Math.max(40,w-(w<390?84:226));
        put(search,layout.contentX()+30,72,Math.max(1,searchWidth-62),40);
        boolean create=state.page==StoreState.Page.CONTENT&&state.tab==Tab.CREATE&&state.modal==StoreState.Modal.NONE&&!small();
        boolean publish=state.modal==StoreState.Modal.PUBLISH;
        nameField.setSelfVisible(create||publish);
        if(publish){int mw=Math.min(440,widthA-32),mh=Math.min(390,heightA-32);int mx=(widthA-mw)/2,my=(heightA-mh)/2;
            int nameY=mh<340?66:104;put(nameField,mx+28,my+nameY,mw-56,32);}
        else if(create){int cx=layout.contentX(),cy=layout.feedY()-Math.round(state.scroll);boolean wide=w>=620;
            int split=wide?w/2+15:0,previewH=Math.min(160,Math.round(w*9F/16));
            int fy=wide?cy+88:cy+previewH+136;put(nameField,cx+split+11,fy+10,Math.max(1,w-split-22),36);}
        if(!browse)search.setFocused(false);
        if(!create&&!publish||create&&new UiRect(nameField.xA,nameField.yA,nameField.widthA,nameField.heightA)
                .intersect(new UiRect(layout.contentX(),layout.feedY(),layout.contentWidth(),layout.feedHeight())).isEmpty())nameField.setFocused(false);
    }

    private static void put(CustomGuiScreen c,int x,int y,int w,int h){c.setXA(x);c.setYA(y);c.setWidthA(w);c.setHeightA(h);}

    @Override public void updatePanelDimensions(int mouseX,int mouseY) {
        if(layout!=null){var local=screenToLocal(mouseX,mouseY);this.mouseX=local.x();this.mouseY=local.y();}
        positionInputs();super.updatePanelDimensions(mouseX,mouseY);
        if(deferredSearchFocus&&search.isSelfVisible()){search.setFocused(true);deferredSearchFocus=false;}
    }

    @Override public void draw(float opacity) {
        if(layout==null)return;
        hits.clear();hitClips.clear();
        UiDrawContext context=UiDrawContext.current();
        if(context==null)return;
        try(UiDrawContext.Scope ignored=context.push()) {
            context.translate(xA,yA);
            ClientAppChrome.window(layout);
            if(small()) {paintSmall();return;}
            paintSidebar();
            paintTopbar();
            boolean modalOpen=state.modal!=StoreState.Modal.NONE;
            if(state.page==StoreState.Page.CONTENT&&state.tab!=Tab.CREATE)paintTools();
            paintFeed();
            if(modalOpen){hits.clear();rect(0,0,widthA,heightA,14,0x550E2640);paintModal();}
            else if(!state.menu.isEmpty()){hits.clear();paintMenu();}
            paintKeyboardFocus();
            paintTooltip();
        }
        // Inputs inherit the same content transform and clipping as their painted frames.
        try(UiDrawContext.Scope ignored=context.push()) {
            context.translate(xA,yA);
            if(search.isSelfVisible())search.render(context,opacity);
            if(nameField.isSelfVisible()) {
                try(UiDrawContext.Scope inputScope=context.push()) {
                    if(state.modal==StoreState.Modal.NONE)context.pushClip(new UiRect(layout.contentX(),layout.feedY(),layout.contentWidth(),layout.feedHeight()));
                    nameField.render(context,opacity);
                }
            }
            paintStatus();
        }
    }

    private void paintSmall(){jello(heading,"Content store",22,24,TEXT);text("Increase the window size or lower GUI scale.",22,62,12,MUTED);
        button("small-back",22,96,100,32,"Back",false,true,actions::back);}

    private void paintSidebar(){
        ClientAppChrome.Section selected=state.page==StoreState.Page.SCRIPTS?ClientAppChrome.Section.SCRIPTS:
                state.page==StoreState.Page.RECORDING?ClientAppChrome.Section.RECORDING:ClientAppChrome.Section.CONTENT;
        ClientAppChrome.sidebar(layout,selected,state.user,state.version,mouseX,mouseY,(box,section)->
                hit(box,switch(section){case CONTENT->"Content";case CHAT->"Chat";case SCRIPTS->"Scripts";case RECORDING->"Recording";},()->{state.menu="";state.scroll=0;keyboardIndex=-1;search.setFocused(false);
                    switch(section){case CHAT->actions.openChat();case RECORDING->actions.openRecording();
                        case CONTENT->state.page=StoreState.Page.CONTENT;case SCRIPTS->state.page=StoreState.Page.SCRIPTS;}
                    positionInputs();},true));
        if(heightA>480){float y=heightA-125;icon("help",layout.iconSidebar()?24:29,y,15,QUIET);
            if(!layout.iconSidebar())text("Quick guide",54,y,11,QUIET);
            hit(new UiRect(12,y-8,layout.sidebar()-24,32),"Quick guide",()->openModal(StoreState.Modal.HELP),true);}
    }

    private void paintTopbar(){float x=layout.contentX(),w=layout.contentWidth();
        iconButton("back",x,24,30,"back","Back",actions::back,true);
        if(w>670)text("Content store",x+38,34,11,QUIET);
        float tabsW=Math.min(216,w-76),tabWidth=(tabsW-6)/3,tx=x+(w-tabsW)/2;rect(tx,24,tabsW,32,7,FIELD);
        String[] labels={"Local","Store","Create"};Tab[] tabs={Tab.LOCAL,Tab.STORE,Tab.CREATE};
        for(int i=0;i<3;i++){Tab tab=tabs[i];boolean selected=state.tab==tab&&state.page==StoreState.Page.CONTENT;float bx=tx+3+i*tabWidth;
            boolean hot=over(new UiRect(bx,27,tabWidth,26));if(selected||hot)rect(bx,27,tabWidth,26,5,selected?ACCENT:HOVER);
            centered(labels[i],bx,27,tabWidth,26,11,selected?INK:MUTED);
            hit(new UiRect(bx,27,tabWidth,26),labels[i],()->selectTab(tab),true);}
        iconButton("close",x+w-30,24,30,"close","Close",actions::closeWindow,true);
    }

    private void paintTools(){float x=layout.contentX(),w=layout.contentWidth();boolean narrow=w<390;
        float searchW=Math.max(40,w-(narrow?84:226));
        rect(x,72,searchW,40,10,FIELD);if(search.isFocused())UiPrimitives.stroke(x,72,searchW,40,10,1,ACCENT);
        icon("search",x+12,84,16,QUIET);
        if(!state.query.isEmpty())iconButton("clear-search",x+searchW-28,80,24,"close","Clear search",()->{state.query="";syncSearch();},true);
        else if(searchW>260)text("/",x+searchW-19,85,12,QUIET);
        float sortX=x+searchW+10,sortW=narrow?30:104;
        button("sort",sortX,72,sortW,40,narrow?"":sortLabel(),false,true,()->toggleMenu("sort"));
        icon("down",sortX+sortW-21,87,12,MUTED);
        float publishX=sortX+sortW+10,publishW=narrow?30:92;
        button("publish",publishX,72,publishW,40,narrow?"+":"+  Publish",false,!state.busy,()->openModal(StoreState.Modal.PUBLISH));
        float fy=124;
        String[] labels={"All","Featured","Installed","Mine"};Filter[] filters={Filter.ALL,Filter.FEATURED,Filter.INSTALLED,Filter.MINE};
        float fx=x;int filterSize=w<340?9:10;
        for(int i=0;i<labels.length;i++){Filter f=filters[i];float cw=ClientAppChrome.width(labels[i],filterSize)+(w<340?13:20);boolean selected=state.filter==f;
            rect(fx,fy,cw,26,6,selected?TINT:over(new UiRect(fx,fy,cw,26))?FIELD:0);
            centered(labels[i],fx,fy,cw,26,filterSize,selected?ACCENT:MUTED);
            hit(new UiRect(fx,fy,cw,26),labels[i],()->{state.filter=f;state.scroll=0;state.menu="";keyboardIndex=-1;},true);fx+=cw+4;
        }
        boolean wrap=w<470;float categoryX=wrap?x:fx+8,categoryY=wrap?160:fy;
        String category=state.category.equals("All")?"Category":state.category;float categoryW=Math.min(110,ClientAppChrome.width(category,10)+30);
        centered(fit(category,10,(int)categoryW-24),categoryX,categoryY,categoryW-10,26,10,state.category.equals("All")?MUTED:ACCENT);
        icon("down",categoryX+categoryW-17,categoryY+9,11,MUTED);
        hit(new UiRect(categoryX,categoryY,categoryW,26),"Category",()->toggleMenu("category"),true);

        float visualX=x+w-29,visualY=wrap?165:129;
        if(w>=620||wrap)text("Apply visuals",visualX-86,visualY-1,10,MUTED);
        float visualProgress=motion.value("apply-visuals",state.applyVisuals);
        rect(visualX,visualY,29,16,8,ClientUiMotion.color(0xFFC5D0DF,ACCENT,visualProgress));
        rect(visualX+2+13*visualProgress,visualY+2,12,12,6,0xFFF8FBFF);
        hit(new UiRect(visualX-5,visualY-5,39,26),"Apply visuals: include HUD, theme and rendering settings",()->actions.setVisuals(!state.applyVisuals),!state.busy);
    }

    private void paintFeed(){float x=layout.contentX(),y=layout.feedY(),w=layout.contentWidth(),h=layout.feedHeight();
        UiRect bounds=new UiRect(x,y,w,h);UiDrawContext context=UiDrawContext.current();
        try(UiDrawContext.Scope ignored=context.push()){
            context.pushClip(bounds);hitClips.add(bounds);
            float base=y-state.scroll;
            if(state.page!=StoreState.Page.CONTENT){paintInfo(x,base,w);contentHeight=300;}
            else if(state.tab==Tab.CREATE)contentHeight=paintCreate(x,base,w);
            else if(state.home())contentHeight=paintHome(x,base,w);
            else contentHeight=paintResults(x,base,w);
            hitClips.remove(hitClips.size()-1);
        }
        state.scroll=StoreLayout.clampScroll(state.scroll,contentHeight,h);
        if(contentHeight>h){float thumb=Math.max(24,h*h/contentHeight),sy=y+(h-thumb)*state.scroll/(contentHeight-h);
            rect(x+w-3,sy,3,thumb,2,0xFFB8C7DA);}
    }

    private float paintHome(float x,float y,float w){float start=y;List<Item> heroes=StoreCatalog.hero(state.items);float hh=layout.heroHeight();
        if(!heroes.isEmpty()){state.heroIndex=Math.floorMod(state.heroIndex,heroes.size());paintHero(heroes.get(state.heroIndex),heroes.size(),x,y,w,hh);}
        else paintWelcome(x,y,w,hh);
        y+=hh+20;
        List<Item> top=StoreCatalog.top(state.items);boolean hasRanking=!top.isEmpty();
        if(top.isEmpty()){top=StoreCatalog.filter(state.items,Tab.STORE,Filter.ALL,"All","",Sort.NAME).stream().limit(10).toList();}
        topY=y+31;topWidth=top.size()*(hasRanking?192:140)-(hasRanking?20:12);
        paintShelf(x,y,w,hasRanking?"Top 10":"Browse collection",hasRanking?"By installs":"Install statistics unavailable",top,hasRanking,false);
        y+=149;
        List<Item> trending=StoreCatalog.trending(state.items);String trendingHint="Recently updated";
        if(trending.isEmpty()){trending=state.items.stream().filter(Item::installed).limit(12).toList();trendingHint="Your collection";}
        if(trending.isEmpty())trending=state.items.stream().limit(12).toList();
        trendingY=y+31;trendingWidth=trending.size()*140-12;
        paintShelf(x,y,w,StoreCatalog.trending(state.items).isEmpty()?"Your collection":"Trending now",trendingHint,trending,false,true);
        return y+134-start;
    }

    private void paintHero(Item item,int count,float x,float y,float w,float h){
        artwork.draw(item.artwork(),x,y,w,h,10,1);
        int white=0xFFFFFFFF;float pad=w<430?20:28;
        text(item.featured()?"FEATURED COLLECTION":"MADE FOR JELLO",x+pad,y+18,9,0xFFD5E4F4);
        text(String.format("%02d / %02d",state.heroIndex+1,count),x+w-70,y+18,10,0xFFD5E4F4);
        int titleSize=w<430?22:28;
        text(fit(item.title(),titleSize,(int)w-110),x+pad,y+56,titleSize,white);
        text(fit(item.author()+" · "+item.category()+" · "+item.activity(),11,(int)w-90),x+pad,y+96,11,0xFFD5E4F4);
        if(h>=210)text(fit(item.description().replace('\n',' '),12,(int)w-90),x+pad,y+124,12,0xFFDFEAF6);
        button("hero-activate",x+pad,y+h-51,100,32,activation(item),true,canActivate(item),()->actions.activate(item));
        UiRect details=new UiRect(x+pad+114,y+h-51,88,32);
        centered("Details  ›",(float)details.x(),(float)details.y(),88,32,11,white);hit(details,"Details  ›",()->showDetails(item),true);
        if(count>1){iconButton("hero-prev",x+8,y+h*.46F,26,"left","Previous featured item",()->changeHero(-1),true);
            iconButton("hero-next",x+w-34,y+h*.46F,26,"right","Next featured item",()->changeHero(1),true);
            float dx=x+w-25-count*13;
            for(int i=0;i<count;i++){int slide=i;boolean selected=i==state.heroIndex;
                rect(dx,y+h-21,selected?16:4,4,2,selected?white:0xFF9CB4D0);
                hit(new UiRect(dx-3,y+h-29,19,21),"Featured slide "+(i+1),()->{state.heroIndex=slide;state.heroChangedAt=System.currentTimeMillis();},true);dx+=selected?23:12;}
        }
    }

    private void paintWelcome(float x,float y,float w,float h){
        artwork.draw(state.coverIndex,x,y,w,h,10,1);
        text("THE JELLO COLLECTION",x+24,y+18,9,0xFFD5E4F4);
        text("Make Jello yours.",x+24,y+55,w<430?22:28,0xFFFFFFFF);
        String message=state.busy?"Loading the community catalogue…":state.catalogueFailed?"Your local configs are ready. Refresh to retry the catalogue.":"Save a config or explore the community collection.";
        wrap(message,x+24,y+99,(int)w-48,11,0xFFDCE8F5,h<200?1:2);
        button("welcome-refresh",x+24,y+h-48,118,32,state.busy?"Loading…":"Refresh store",true,!state.busy,actions::refresh);
        if(w>340){UiRect create=new UiRect(x+155,y+h-48,132,32);centered("Create a config",x+155,y+h-48,132,32,11,0xFFFFFFFF);hit(create,"Create a config",()->selectTab(Tab.CREATE),true);}
    }

    private void paintShelf(float x,float y,float w,String label,String hint,List<Item> items,boolean ranked,boolean second){
        jello(heading,label,x,y,TEXT);if(w>470)text(hint,x+w-166,y+5,10,QUIET);
        float offset=second?state.trendingOffset:state.topOffset;
        float full=ranked?items.size()*192-20:items.size()*140-12;
        offset=StoreLayout.clampScroll(offset,full,w);if(second)state.trendingOffset=offset;else state.topOffset=offset;
        float finalOffset=offset;
        iconButton(label+"-prev",x+w-45,y-1,20,"left","Previous "+label,()->shiftRail(second,-1),offset>0);
        iconButton(label+"-next",x+w-20,y-1,20,"right","Next "+label,()->shiftRail(second,1),offset+w<full-1);
        UiRect bounds=new UiRect(x,y+28,w,104);
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){
            UiDrawContext.current().pushClip(bounds);hitClips.add(bounds);
            if(items.isEmpty()){rect(x,y+31,w,96,10,RAISED);text(state.busy?"Loading content…":"No content here yet. Refresh the store or create a local config.",x+18,y+69,12,MUTED);}
            for(int i=0;i<items.size();i++){float cx=x+i*(ranked?192:140)-finalOffset;
                if(ranked){text(Integer.toString(i+1),cx+1,y+58,43,i==0?ACCENT:TEXT);cx+=44;}
                if(cx+128>=x&&cx<=x+w)paintCard(items.get(i),cx,y+31,128,96,false);
            }
            hitClips.remove(hitClips.size()-1);
        }
    }

    private float paintResults(float x,float y,float w){List<Item> items=state.results();String label;
        if(!state.query.isBlank())label="Results for “"+state.query+"”";
        else if(state.tab==Tab.LOCAL)label="Your collection";else if(!state.category.equals("All"))label=state.category;
        else label=switch(state.filter){case FEATURED->"Featured collections";case INSTALLED->"Installed content";case MINE->"Made by you";default->"Browse content";};
        text(fit(label,24,(int)w-70),x,y+4,24,TEXT);text(items.size()+" items",x+w-55,y+15,10,QUIET);
        text(fit(state.tab==Tab.LOCAL?"Choose a config to apply, or save your current settings.":"Find a new way to make Jello yours.",12,(int)w),x,y+43,12,MUTED);
        float gridY=y+79;
        if(state.tab==Tab.LOCAL){button("save-current",x,y+70,115,32,"Save current",false,!state.busy,actions::saveCurrent);
            button("open-folder",x+126,y+70,110,32,"Open folder",false,!state.busy,actions::openFolder);gridY=y+122;}
        if(items.isEmpty()){icon("search",x+w/2-17,gridY+40,34,QUIET);centered("No content found",x,gridY+92,w,30,21,TEXT);
            centered(fit("Try another name or clear the filters.",11,(int)w-12),x,gridY+132,w,24,11,MUTED);
            button("reset-filters",x+w/2-60,gridY+176,120,32,"Clear filters",false,true,()->{state.resetBrowse();syncSearch();});
            return gridY-y+244;}
        int columns=w<390?1:w<680?2:3;float gap=16,cw=(w-(columns-1)*gap)/columns,ch=cw*9/16+68;
        for(int i=0;i<items.size();i++){float cx=x+(i%columns)*(cw+gap),cy=gridY+(i/columns)*(ch+16);
            if(cy+ch>=layout.feedY()&&cy<=layout.feedY()+layout.feedHeight())paintCard(items.get(i),cx,cy,cw,ch,true);}
        return gridY-y+(float)Math.ceil(items.size()/(double)columns)*(ch+16)+8;
    }

    private void paintCard(Item item,float x,float y,float w,float h,boolean large){
        UiRect box=new UiRect(x,y,w,h);boolean hot=over(box);
        float hover=motion.value("card/"+item.id(),hot);
        rect(x,y,w,h,large?12:10,RAISED);float imageH=large?w*9/16:h;
        artwork.draw(item.artwork(),x,y,w,imageH,large?12:10,1);
        if(large)rect(x,y+imageH-12,w,12,0,RAISED);
        if(item.official()){rect(x+7,y+7,46,18,4,0xDD101820);text("Official",x+12,y+9,8,0xFFE3ECF2);}
        if(item.installed()){rect(x+w-23,y+8,16,16,8,TINT);icon("check",x+w-19,y+12,8,ACCENT);}
        if(large){text(fit(item.title(),14,(int)w-24),x+12,y+imageH+10,14,TEXT);text(fit(item.author()+" · "+item.activity(),10,(int)w-24),x+12,y+imageH+34,10,MUTED);
            if(state.applied(item))text("Applied",x+w-54,y+h-18,9,ACCENT);
        }else{text(fit(item.title(),11,(int)w-16),x+9,y+h-36,11,0xFFFFFFFF);text(fit(item.author()+" · "+(item.installs()<0?"Config":StoreCatalog.compact(item.installs())),9,(int)w-16),x+9,y+h-19,9,0xFFC1CBD7);}
        if(hover>0)UiPrimitives.stroke(x,y,w,h,large?12:10,1,alpha(ACCENT,hover));
        hit(box,item.title()+" — "+item.author(),()->showDetails(item),true);
    }

    private float paintCreate(float x,float y,float w){
        text(fit("Make it yours. Then share it.",layout.compact()?22:28,(int)w),x,y,layout.compact()?22:28,TEXT);
        text(fit("Save your current settings as a new local collection.",12,(int)w),x,y+43,12,MUTED);
        boolean wide=w>=620;float imageW=wide?w/2-15:w,imageH=Math.min(160,imageW*9/16);
        artwork.draw(state.coverIndex,x,y+83,imageW,imageH,12,1);
        text(fit(collectionName().isBlank()?"Your collection":collectionName(),22,(int)imageW-34),x+18,y+83+imageH-48,22,0xFFFFFFFF);
        for(int i=0;i<3;i++){int cover=i;float bx=x+i*68;artwork.draw(i,bx,y+83+imageH+12,58,35,6,1);
            if(state.coverIndex==i)UiPrimitives.stroke(bx,y+83+imageH+12,58,35,6,2,ACCENT);
            hit(new UiRect(bx,y+83+imageH+12,58,35),"Cover "+(i+1),()->state.coverIndex=cover,true);}
        float fx=wide?x+w/2+15:x,fy=wide?y+88:y+imageH+136,fw=wide?w/2-15:w;
        text("Collection name",fx,fy-10,11,MUTED);inputFrame(nameField);
        wrap("The current module settings are saved as a separate profile. Your active profile stays selected.",fx,fy+65,(int)fw,12,MUTED,3);
        button("create-save",fx,fy+139,130,34,state.busy?"Saving…":"Save collection",true,!state.busy&&!collectionName().isBlank(),()->actions.saveAs(collectionName()));
        textButton("create-publish",fx,fy+187,140,30,"Publish a local config  ›",()->openModal(StoreState.Modal.PUBLISH));
        return Math.max(83+imageH+60,fy-y+230);
    }

    private void paintInfo(float x,float y,float w){boolean scripts=state.page==StoreState.Page.SCRIPTS;
        text(scripts?"Scripts":"Recording",x,y+12,28,TEXT);
        wrap(scripts?"Your local script workspace is ready. Script installation and execution are not available in this client yet.":"Recording is waiting for its concept design. Your existing client controls remain available.",x,y+66,(int)w-20,14,MUTED,4);
        if(scripts)button("scripts-folder",x,y+166,130,34,"Open config folder",false,true,actions::openFolder);
        else textButton("recording-content",x,y+166,160,34,"Back to content  ›",()->{state.page=StoreState.Page.CONTENT;state.scroll=0;});}

    private void paintModal(){
        if(state.modal==StoreState.Modal.DETAILS){paintDetails();return;}
        int mw=Math.min(state.modal==StoreState.Modal.PUBLISH?440:500,widthA-32),mh=Math.min(state.modal==StoreState.Modal.PUBLISH?390:330,heightA-32);
        float x=(widthA-mw)/2F,y=(heightA-mh)/2F;boolean compact=mh<340;
        rect(x,y,mw,mh,12,PANEL);UiPrimitives.stroke(x,y,mw,mh,12,1,ClientAppChrome.BORDER);
        iconButton("modal-close",x+mw-40,y+10,28,"close","Close dialog",this::closeModal,true);
        if(state.modal==StoreState.Modal.HELP){text("Make Jello yours.",x+24,y+22,24,TEXT);
            wrap("Store holds community configs. Local holds your saved collection. Install saves a copy; Apply loads it. Turn off Apply visuals to keep your current HUD and theme.",x+24,y+68,mw-48,12,MUTED,6);
            if(mh>280)text("/  Search       ← →  Featured       Esc  Back",x+24,y+mh-42,11,TEXT);return;}
        text("Share your collection",x+24,y+18,compact?20:24,TEXT);
        if(!compact)text("Export a local config for the community.",x+24,y+57,11,MUTED);
        int nameY=compact?66:104,sourceY=compact?128:180;
        text("Publication name (optional)",x+28,y+nameY-23,10,MUTED);inputFrame(nameField);
        List<Item> locals=state.items.stream().filter(Item::installed).toList();
        text("Local config",x+28,y+sourceY-23,10,MUTED);
        if(!locals.isEmpty()){state.sourceIndex=Math.floorMod(state.sourceIndex,locals.size());Item source=locals.get(state.sourceIndex);
            button("publish-source",x+28,y+sourceY,mw-56,32,fit(source.title()+"  ▾",12,mw-90),false,!state.busy,()->state.sourceIndex=(state.sourceIndex+1)%locals.size());
            if(!compact)wrap("GitHub opens for you to review and submit the exported file.",x+28,y+235,mw-56,11,MUTED,2);
            button("publish-export",x+24,y+mh-48,112,32,"Export only",false,!state.busy,()->actions.export(source,false));
            button("publish-submit",x+mw-180,y+mh-48,156,32,"Export & submit  ↗",true,!state.busy,()->actions.export(source,true));
        }else{wrap("Save a local collection in Create first.",x+28,y+sourceY,mw-56,12,MUTED,2);
            button("publish-create",x+24,y+mh-48,160,32,"Create a collection",true,true,()->{closeModal();selectTab(Tab.CREATE);});}
    }

    private void paintDetails(){Item item=state.detail();if(item==null){closeModal();return;}
        float mw=Math.min(520,widthA-32),mh=Math.min(510,heightA-32),x=(widthA-mw)/2,y=(heightA-mh)/2;
        boolean shortView=mh<400;
        rect(x,y,mw,mh,12,PANEL);UiPrimitives.stroke(x,y,mw,mh,12,1,ClientAppChrome.BORDER);
        float coverH=shortView?Math.max(58,mh*.25F):Math.min(180,mh*.36F);
        artwork.draw(item.artwork(),x,y,mw,coverH,12,1);rect(x,y+coverH-12,mw,12,0,PANEL);
        iconButton("details-close",x+mw-40,y+10,28,"close","Close details",this::closeModal,true);
        float cy=y+coverH+12;
        text(fit(item.title(),shortView?20:25,(int)mw-48),x+24,cy,shortView?20:25,TEXT);
        text(fit(item.author()+" · "+item.category()+(item.official()?" · Official":""),11,(int)mw-48),x+24,cy+34,11,MUTED);
        int maxLines=shortView?1:mh<470?2:3;
        if(mh>=300)wrap(item.description().replace('\n',' '),x+24,cy+61,(int)mw-48,12,MUTED,maxLines);
        if(mh>=400){float footer=y+mh-114;rect(x+24,footer-12,mw-48,1,0,ClientAppChrome.BORDER);
            text(item.installs()<0?"—":StoreCatalog.compact(item.installs()),x+24,footer,16,TEXT);text("INSTALLS",x+24,footer+25,9,QUIET);
            text(item.installed()?"Installed":"Store",x+160,footer,16,TEXT);text("SOURCE",x+160,footer+25,9,QUIET);}
        button("details-activate",x+24,y+mh-46,110,32,activation(item),true,canActivate(item),()->actions.activate(item));
        if(item.installed())textButton("details-export",x+145,y+mh-46,92,32,"Export  ↗",()->actions.export(item,false));
        if(mw>430)text(state.applyVisuals?"Includes visuals":"Keeps your visuals",x+mw-155,y+mh-38,10,QUIET);
    }

    private void paintMenu(){float x=layout.contentX(),w=layout.contentWidth(),mx,my,mw=154;
        List<String> labels;List<Runnable> callbacks=new ArrayList<>();
        if(state.menu.equals("sort")){mx=x+w-(w<390?74:216);my=119;labels=List.of("Popular","Newest","Name");
            for(Sort sort:Sort.values())callbacks.add(()->{state.sort=sort;state.scroll=0;state.menu="";});}
        else{mx=Math.min(x+270,x+w-mw);my=layout.contentWidth()<470?191:157;labels=StoreCatalog.categories(state.items);
            for(String category:labels)callbacks.add(()->{state.category=category;state.scroll=0;state.menu="";});}
        mx=Math.max(x,Math.min(mx,widthA-mw-12));
        int rows=Math.min(Math.min(labels.size(),8),Math.max(1,(heightA-30)/32));my=Math.max(10,Math.min(my,heightA-rows*32-22));
        rect(mx,my,mw,rows*32+10,8,PANEL);UiPrimitives.stroke(mx,my,mw,rows*32+10,8,1,ClientAppChrome.BORDER);
        for(int i=0;i<rows;i++){String label=labels.get(i);boolean selected=state.menu.equals("sort")?label.equals(sortLabel()):label.equals(state.category);
            float ry=my+5+i*32;UiRect box=new UiRect(mx+5,ry,mw-10,32);if(over(box))rect(mx+5,ry,mw-10,32,6,HOVER);
            text(fit(label.equals("All")?"All categories":label,11,(int)mw-42),mx+15,ry+9,11,selected?ACCENT:MUTED);
            if(selected)icon("check",mx+mw-25,ry+10,12,ACCENT);
            hit(box,label,callbacks.get(i),true);}
    }

    private void paintStatus(){if(state.status.isBlank()||System.currentTimeMillis()>state.statusUntil&&!state.busy)return;
        String label=state.status;int max=Math.max(80,layout.contentWidth()-32);List<String> lines=lines(label,11,max-30,2);
        int w=Math.min(max,lines.stream().mapToInt(s->ClientAppChrome.width(s,11)).max().orElse(0)+32),h=lines.size()*17+20;
        float x=layout.contentX()+(layout.contentWidth()-w)/2F,y=heightA-h-16;
        rect(x,y,w,h,8,PANEL);UiPrimitives.stroke(x,y,w,h,8,1,state.statusError?ClientAppChrome.DANGER:ClientAppChrome.BORDER);
        for(int i=0;i<lines.size();i++)text(lines.get(i),x+16,y+10+i*17,11,state.statusError?ClientAppChrome.DANGER:TEXT);
    }

    private void paintKeyboardFocus(){if(keyboardIndex>=0&&keyboardIndex<hits.size()){Hit h=hits.get(keyboardIndex);if(h.enabled())UiPrimitives.stroke((float)h.rect.x()-2,(float)h.rect.y()-2,(float)h.rect.width()+4,(float)h.rect.height()+4,8,1.5F,ACCENT);}}
    private void paintTooltip(){Hit hover=hitAt(mouseX,mouseY);String label=hover==null?"":hover.label;
        if(!label.equals(hoverLabel)){hoverLabel=label;hoverSince=System.currentTimeMillis();}
        if(label.isEmpty()||System.currentTimeMillis()-hoverSince<950||state.modal!=StoreState.Modal.NONE)return;
        if(!(layout.iconSidebar()||label.startsWith("Apply visuals")))return;
        int tw=Math.min(300,ClientAppChrome.width(label,10)+20);float tx=(float)Math.min(widthA-tw-8,mouseX+13),ty=(float)Math.min(heightA-32,mouseY+20);
        rect(tx,ty,tw,26,7,PANEL);UiPrimitives.stroke(tx,ty,tw,26,7,1,ClientAppChrome.BORDER);text(fit(label,10,tw-20),tx+10,ty+7,10,TEXT);
    }

    private String activation(Item item){return state.busyItem.equals(item.id())&&state.busy?"Installing…":state.applied(item)?"Applied":item.installed()?"Apply":"Install";}
    private boolean canActivate(Item item){return !state.busy&&!state.applied(item);}
    private String sortLabel(){return switch(state.sort){case POPULAR->"Popular";case NEWEST->"Newest";case NAME->"Name";};}
    private void selectTab(Tab tab){state.page=StoreState.Page.CONTENT;state.tab=tab;state.resetBrowse();syncSearch();keyboardIndex=-1;positionInputs();}
    private void toggleMenu(String name){state.menu=state.menu.equals(name)?"":name;keyboardIndex=-1;}
    private void openModal(StoreState.Modal modal){state.modal=modal;state.menu="";search.setFocused(false);keyboardIndex=-1;positionInputs();}
    private void showDetails(Item item){state.detailId=item.id();openModal(StoreState.Modal.DETAILS);}
    public boolean closeModal(){if(state.modal==StoreState.Modal.NONE)return false;state.modal=StoreState.Modal.NONE;state.detailId="";nameField.setFocused(false);keyboardIndex=-1;positionInputs();return true;}
    public void changeHero(int delta){int count=StoreCatalog.hero(state.items).size();if(count>0){state.heroIndex=Math.floorMod(state.heroIndex+delta,count);state.heroChangedAt=System.currentTimeMillis();}}
    private void shiftRail(boolean second,int direction){if(second)state.trendingOffset=StoreLayout.clampScroll(state.trendingOffset+direction*280,trendingWidth,layout.contentWidth());else state.topOffset=StoreLayout.clampScroll(state.topOffset+direction*384,topWidth,layout.contentWidth());}

    private void button(String id,float x,float y,float w,float h,String label,boolean primary,boolean enabled,Runnable action){
        UiRect box=new UiRect(x,y,w,h);float hover=motion.value("button/"+id,enabled&&over(box));
        int fill=primary?ClientUiMotion.color(ACCENT,ACCENT_HOVER,hover):ClientUiMotion.color(FIELD,HOVER,hover);
        rect(x,y,w,h,7,enabled?fill:alpha(fill,.42F));centered(label,x,y,w,h,11,primary?INK:enabled?TEXT:QUIET);hit(box,label,action,enabled);
    }
    private void textButton(String id,float x,float y,float w,float h,String label,Runnable action){UiRect box=new UiRect(x,y,w,h);centered(label,x,y,w,h,11,over(box)?TEXT:MUTED);hit(box,label,action,true);}
    private void iconButton(String id,float x,float y,float size,String type,String label,Runnable action,boolean enabled){UiRect box=new UiRect(x,y,size,size);boolean hot=enabled&&over(box);
        float hover=motion.value("icon/"+id,hot);
        int base=type.equals("left")||type.equals("right")?0xEBF1F6FC:0x00E1EBF8;
        if(hover>0||base>>>24!=0)rect(x,y,size,size,size/2,ClientUiMotion.color(base,HOVER,hover));
        icon(type,x+(size-15)/2,y+(size-15)/2,15,enabled?hot?TEXT:MUTED:alpha(QUIET,.4F));hit(box,label,action,enabled);}
    private void inputFrame(TextField input){rect(input.xA-10,input.yA-1,input.widthA+20,input.heightA+2,8,FIELD);UiPrimitives.stroke(input.xA-10,input.yA-1,input.widthA+20,input.heightA+2,8,1,input.isFocused()?ACCENT:ClientAppChrome.BORDER);}
    private void hit(UiRect box,String label,Runnable action,boolean enabled){UiRect clipped=box;for(UiRect clip:hitClips)clipped=clipped.intersect(clip);if(!clipped.isEmpty())hits.add(new Hit(clipped,label,action,enabled));}
    private boolean over(UiRect box){if(!box.contains(mouseX,mouseY))return false;for(UiRect clip:hitClips)if(!clip.contains(mouseX,mouseY))return false;return true;}
    private Hit hitAt(double x,double y){for(int i=hits.size()-1;i>=0;i--)if(hits.get(i).rect.contains(x,y))return hits.get(i);return null;}

    private boolean inputVisibleAt(double x,double y){return state.modal!=StoreState.Modal.NONE||new UiRect(layout.contentX(),layout.feedY(),layout.contentWidth(),layout.feedHeight()).contains(x,y);}

    @Override public boolean onClick(int mx,int my,int button){keyboardIndex=-1;var point=screenToLocal(mx,my);mouseX=point.x();mouseY=point.y();
        if(state.modal!=StoreState.Modal.NONE){if(nameField.isSelfVisible()&&nameField.method13114(mx,my)){nameField.onClick(mx,my,button);return true;}pressed=hitAt(mouseX,mouseY);return true;}
        if(!state.menu.isEmpty()){Hit menuHit=hitAt(mouseX,mouseY);boolean inMenu=menuHit!=null&&(state.menu.equals("sort")?List.of("Popular","Newest","Name").contains(menuHit.label):StoreCatalog.categories(state.items).contains(menuHit.label));
            if(inMenu){pressed=menuHit;return true;}state.menu="";pressed=null;return true;}
        if(search.isSelfVisible()&&search.method13114(mx,my)){nameField.setFocused(false);search.onClick(mx,my,button);return true;}
        if(nameField.isSelfVisible()&&nameField.method13114(mx,my)&&inputVisibleAt(mouseX,mouseY)){search.setFocused(false);nameField.onClick(mx,my,button);return true;}
        search.setFocused(false);nameField.setFocused(false);pressed=hitAt(mouseX,mouseY);return true;
    }
    @Override public void onClick2(int mx,int my,int button){search.onClick2(mx,my,button);nameField.onClick2(mx,my,button);var p=screenToLocal(mx,my);Hit release=hitAt(p.x(),p.y());
        if(button==0&&pressed!=null&&release!=null&&release.label.equals(pressed.label)&&release.rect.equals(pressed.rect)&&release.enabled){Runnable action=release.action;pressed=null;action.run();}else pressed=null;}
    @Override public void onScroll(float amount){if(layout==null||state.modal!=StoreState.Modal.NONE||!state.menu.isEmpty())return;
        if(mouseX<layout.contentX()||mouseX>layout.contentX()+layout.contentWidth()||mouseY<layout.feedY()||mouseY>layout.feedY()+layout.feedHeight())return;
        boolean shift=false;try{long window=net.minecraft.client.Minecraft.getInstance().getMainWindow().getHandle();shift=GLFW.glfwGetKey(window,GLFW.GLFW_KEY_LEFT_SHIFT)==GLFW.GLFW_PRESS||GLFW.glfwGetKey(window,GLFW.GLFW_KEY_RIGHT_SHIFT)==GLFW.GLFW_PRESS;}catch(Exception ignored){}
        if(shift&&state.home()){float localY=(float)mouseY;if(localY>=topY&&localY<topY+104)state.topOffset=StoreLayout.clampScroll(state.topOffset-amount*58,topWidth,layout.contentWidth());else if(localY>=trendingY&&localY<trendingY+104)state.trendingOffset=StoreLayout.clampScroll(state.trendingOffset-amount*58,trendingWidth,layout.contentWidth());}
        else state.scroll=StoreLayout.clampScroll(state.scroll-amount*48,contentHeight,layout.feedHeight());
    }

    @Override public void keyPressed(int key){
        if(key==GLFW.GLFW_KEY_ESCAPE){if(closeModal())return;if(!state.menu.isEmpty()){state.menu="";return;}if(search.isFocused()){search.setFocused(false);if(!state.query.isEmpty()){state.query="";syncSearch();}return;}
            if(!state.query.isEmpty()||state.filter!=Filter.ALL||!state.category.equals("All")||state.tab!=Tab.STORE||state.page!=StoreState.Page.CONTENT){selectTab(Tab.STORE);return;}actions.back();return;}
        if(key==GLFW.GLFW_KEY_TAB){search.setFocused(false);nameField.setFocused(false);int direction=1;try{long window=net.minecraft.client.Minecraft.getInstance().getMainWindow().getHandle();if(GLFW.glfwGetKey(window,GLFW.GLFW_KEY_LEFT_SHIFT)==GLFW.GLFW_PRESS)direction=-1;}catch(Exception ignored){}
            if(!hits.isEmpty())keyboardIndex=Math.floorMod(keyboardIndex+direction,hits.size());return;}
        if((key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_SPACE)&&!search.isFocused()&&!nameField.isFocused()&&keyboardIndex>=0&&keyboardIndex<hits.size()){Hit h=hits.get(keyboardIndex);if(h.enabled)h.action.run();return;}
        if(search.isFocused()||nameField.isFocused()){if(search.isFocused())search.keyPressed(key);else nameField.keyPressed(key);return;}
        if(key==GLFW.GLFW_KEY_SLASH&&state.modal==StoreState.Modal.NONE){if(state.tab==Tab.CREATE||state.page!=StoreState.Page.CONTENT)selectTab(Tab.STORE);deferredSearchFocus=true;return;}
        if(state.modal==StoreState.Modal.NONE&&state.home()&&(key==GLFW.GLFW_KEY_LEFT||key==GLFW.GLFW_KEY_RIGHT)){changeHero(key==GLFW.GLFW_KEY_LEFT?-1:1);return;}
        if(state.modal==StoreState.Modal.NONE&&(key==GLFW.GLFW_KEY_PAGE_DOWN||key==GLFW.GLFW_KEY_PAGE_UP))state.scroll=StoreLayout.clampScroll(state.scroll+(key==GLFW.GLFW_KEY_PAGE_DOWN?1:-1)*layout.feedHeight()*.8F,contentHeight,layout.feedHeight());
    }
    @Override public void charTypedCodePoint(int point){if(search.isFocused())search.charTypedCodePoint(point);else if(nameField.isFocused())nameField.charTypedCodePoint(point);}
    @Override public void charTyped(char typed){if(search.isFocused())search.charTyped(typed);else if(nameField.isFocused())nameField.charTyped(typed);}
    @Override public boolean method13227(){return search.isFocused()||nameField.isFocused();}

    private static int alpha(int color,float opacity){return RenderUtil2.applyAlpha(color,opacity);}
    private static void rect(float x,float y,float w,float h,float r,int color){if((color>>>24)!=0)UiPrimitives.roundedRect(x,y,w,h,r,color);}
    private static void text(String value,float x,float y,int size,int color){ClientAppChrome.text(value,x,y,size,color);}
    private static void jello(TrueTypeFont font,String value,float x,float y,int color){RenderUtil.drawString(font,x,y,value,color);}
    private static void centered(String value,float x,float y,float w,float h,int size,int color){text(value,x+(w-ClientAppChrome.width(value,size))/2,y+(h-ClientAppChrome.height(size))/2,size,color);}
    private static String fit(String value,int size,int width){return ClientAppChrome.fit(value,size,width);}
    private static List<String> lines(String value,int size,int width,int max){List<String> result=new ArrayList<>();String rest=value==null?"":value.strip();
        while(!rest.isEmpty()&&result.size()<max){if(ClientAppChrome.width(rest,size)<=width){result.add(rest);break;}int end=0,lastSpace=-1;
            while(end<rest.length()){int next=rest.offsetByCodePoints(end,1);if(ClientAppChrome.width(rest.substring(0,next),size)>width)break;if(Character.isWhitespace(rest.charAt(end)))lastSpace=end;end=next;}
            if(end==0)end=rest.offsetByCodePoints(0,1);if(lastSpace>0)end=lastSpace;
            String line=rest.substring(0,end).stripTrailing();rest=rest.substring(end).stripLeading();result.add(result.size()==max-1?fit(line+"…",size,width):line);}
        return result;}
    private static void wrap(String value,float x,float y,int width,int size,int color,int max){List<String> lines=lines(value,size,width,max);for(int i=0;i<lines.size();i++)text(lines.get(i),x,y+i*(ClientAppChrome.lineHeight(size)+3),size,color);}

    private static void icon(String name,float x,float y,float size,int color){
        if(name.equals("search")){UiPrimitives.stroke(x+1,y+1,size*.61F,size*.61F,size*.31F,1.3F,color);line(x+size*.62F,y+size*.62F,x+size*.96F,y+size*.96F,1.4F,color);return;}
        if(name.equals("left")||name.equals("right")||name.equals("down")){float c=name.equals("right")?1:-1;
            if(name.equals("down")){line(x+size*.2F,y+size*.35F,x+size*.5F,y+size*.65F,1.4F,color);line(x+size*.5F,y+size*.65F,x+size*.8F,y+size*.35F,1.4F,color);}
            else{line(x+size*(.5F-c*.2F),y+size*.2F,x+size*(.5F+c*.2F),y+size*.5F,1.4F,color);line(x+size*(.5F+c*.2F),y+size*.5F,x+size*(.5F-c*.2F),y+size*.8F,1.4F,color);}return;}
        if(name.equals("back")){line(x+2,y+size/2,x+size-1,y+size/2,1.4F,color);line(x+2,y+size/2,x+7,y+3,1.4F,color);line(x+2,y+size/2,x+7,y+size-3,1.4F,color);return;}
        if(name.equals("close")){line(x+3,y+3,x+size-3,y+size-3,1.4F,color);line(x+3,y+size-3,x+size-3,y+3,1.4F,color);return;}
        if(name.equals("check")){line(x+1,y+size*.5F,x+size*.4F,y+size*.85F,1.3F,color);line(x+size*.4F,y+size*.85F,x+size-1,y+size*.15F,1.3F,color);return;}
        if(name.equals("chat")){UiPrimitives.stroke(x,y,size,size*.72F,3,1.2F,color);line(x+size*.3F,y+size*.72F,x+size*.2F,y+size,1.2F,color);return;}
        if(name.equals("code")){icon("left",x-2,y,size*.7F,color);icon("right",x+size*.4F,y,size*.7F,color);return;}
        if(name.equals("record")){UiPrimitives.stroke(x,y,size,size,4,1.2F,color);rect(x+size*.35F,y+size*.35F,size*.3F,size*.3F,2,color);return;}
        if(name.equals("help")){UiPrimitives.stroke(x,y,size,size,size/2,1.2F,color);centered("?",x,y-1,size,size,12,color);return;}
        if(name.equals("user")){rect(x+size*.3F,y,size*.4F,size*.4F,size*.2F,color);rect(x+size*.12F,y+size*.54F,size*.76F,size*.42F,size*.2F,color);return;}
        if(name.equals("cube")){float cx=x+size/2,cy=y+size/2;line(cx,y,x+size,y+size*.25F,1.2F,color);line(x+size,y+size*.25F,x+size,y+size*.75F,1.2F,color);line(x+size,y+size*.75F,cx,y+size,1.2F,color);line(cx,y+size,x,y+size*.75F,1.2F,color);line(x,y+size*.75F,x,y+size*.25F,1.2F,color);line(x,y+size*.25F,cx,y,1.2F,color);line(x,y+size*.25F,cx,cy,1.2F,color);line(x+size,y+size*.25F,cx,cy,1.2F,color);line(cx,cy,cx,y+size,1.2F,color);}
    }
    private static void line(float x1,float y1,float x2,float y2,float thickness,int color){float length=(float)Math.hypot(x2-x1,y2-y1);if(length<.01F)return;
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()){UiDrawContext.current().translate(x1,y1);UiDrawContext.current().rotate(Math.atan2(y2-y1,x2-x1));rect(0,-thickness/2,length,thickness,thickness/2,color);}}
    @Override public void close(){artwork.close();}
}
