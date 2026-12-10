package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import java.util.List;

/** Render-thread state; asynchronous tasks publish results only through the owning screen. */
public final class StoreState {
    public enum Page { CONTENT, SCRIPTS, RECORDING }
    public enum Modal { NONE, DETAILS, PUBLISH, HELP }
    public Page page = Page.CONTENT;
    public StoreCatalog.Tab tab = StoreCatalog.Tab.STORE;
    public StoreCatalog.Filter filter = StoreCatalog.Filter.ALL;
    public StoreCatalog.Sort sort = StoreCatalog.Sort.POPULAR;
    public String category = "All", query = "", user = "You", version = "";
    public List<StoreCatalog.Item> items = List.of();
    public boolean busy, catalogueLoaded, catalogueFailed, applyVisuals = true;
    public String status = "", activeProfile = "", busyItem = "";
    public boolean statusError;
    public long statusUntil;
    public float scroll, topOffset, trendingOffset;
    public int heroIndex, coverIndex, sourceIndex;
    public long heroChangedAt;
    public Modal modal = Modal.NONE;
    public String detailId = "", menu = "";

    public boolean home() {
        return page == Page.CONTENT && tab == StoreCatalog.Tab.STORE && filter == StoreCatalog.Filter.ALL
                && category.equals("All") && query.isBlank() && sort == StoreCatalog.Sort.POPULAR;
    }
    public List<StoreCatalog.Item> results() { return StoreCatalog.filter(items, tab, filter, category, query, sort); }
    public StoreCatalog.Item detail() { return items.stream().filter(i -> i.id().equals(detailId)).findFirst().orElse(null); }
    public boolean applied(StoreCatalog.Item item) {
        return item != null && item.local() != null && item.local().profileName.equalsIgnoreCase(activeProfile);
    }
    public void resetBrowse() { filter=StoreCatalog.Filter.ALL;category="All";query="";scroll=0;menu=""; }
    public void message(String text, boolean error) {
        status=text==null?"":text;statusError=error;statusUntil=System.currentTimeMillis()+6500;
    }
}
