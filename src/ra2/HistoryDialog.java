package ra2;

import arc.Core;
import arc.graphics.Color;
import arc.math.geom.Vec2;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.struct.IntSeq;
import arc.util.Align;
import arc.util.Strings;
import mindustry.core.World;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import ra2.AnnouncementHistory.Entry;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import static mindustry.Vars.control;
import static mindustry.Vars.ui;

/** RA2 独立中央监控室。只为当前页创建控件。 */
final class HistoryDialog extends BaseDialog{
    private static final int pageSize = 25;

    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
    private final Table list = new Table();
    private final ScrollPane pane;
    private final TextButton capacity;
    private final Label pageLabel;
    private String query = "";
    private int page, pages;
    private Entry latest;

    HistoryDialog(){
        super(Core.bundle.get("ra2ann.history.title"));

        Table tools = cont.table().growX().maxWidth(900f).padBottom(6f).get();
        tools.field("", text -> {
            query = text.trim();
            rebuild(0);
        }).growX().minWidth(0f).height(44f).get().setMessageText(Core.bundle.get("ra2ann.history.search"));
        capacity = tools.button("", Icon.edit, 18f, this::editLimit).height(44f).padLeft(4f)
            .tooltip(Core.bundle.get("setting.ra2ann-history-limit.name")).get();
        capacity.getLabel().setWrap(false);
        tools.button(Icon.trash, Styles.cleari, 22f, this::confirmClear).size(44f)
            .disabled(b -> AnnouncementHistory.size() == 0).tooltip(Core.bundle.get("ra2ann.history.clear"));
        cont.row();

        list.top();
        pane = cont.pane(list).scrollX(false).grow().maxWidth(900f).get();
        cont.row();

        buttons.defaults().pad(2f);
        buttons.button("@back", this::hide).size(72f, 44f);
        addCloseListener();
        buttons.button(Icon.left, () -> rebuild(page - 1)).size(42f).disabled(b -> page == 0);
        pageLabel = buttons.add("").minWidth(68f).get();
        pageLabel.setAlignment(Align.center);
        buttons.button(Icon.right, () -> rebuild(page + 1)).size(42f).disabled(b -> page + 1 >= pages);
        buttons.button(Icon.refresh, () -> rebuild(0)).size(42f).tooltip(Core.bundle.get("ra2ann.history.latest"));

        shown(() -> rebuild(0));
        // 停在首页顶部时跟随新播报,翻阅旧记录时保持阅读位置。
        update(() -> {
            if(page == 0 && pane.getScrollY() <= 0f && latest != newest()) rebuild(0);
        });
    }

    private Entry newest(){
        return AnnouncementHistory.size() == 0 ? null : AnnouncementHistory.get(0);
    }

    private void editLimit(){
        ui.showTextInput(Core.bundle.get("setting.ra2ann-history-limit.name"), Core.bundle.get("ra2ann.history.range"),
            4, Integer.toString(AnnouncementHistory.limit()), true, text -> {
                int value = Strings.parseInt(text, -1);
                if(value < 1 || value > 9999){
                    ui.showInfoFade(Core.bundle.get("ra2ann.history.range"));
                    return;
                }
                AnnouncementHistory.setLimit(value);
                rebuild(0);
            });
    }

    private void confirmClear(){
        ui.showConfirm(Core.bundle.get("ra2ann.history.confirm"), () -> {
            AnnouncementHistory.clear();
            rebuild(0);
        });
    }

    private void rebuild(int requestedPage){
        latest = newest();
        // 无搜索词时直接按页访问队列，不扫描或复制整份历史。
        int count = AnnouncementHistory.size();
        IntSeq matches = null;
        if(!query.isEmpty()){
            matches = new IntSeq();
            for(int i = 0; i < count; i++){
                if(AnnouncementHistory.get(i).matches(query)) matches.add(i);
            }
            count = matches.size;
        }

        pages = Math.max(1, (count + pageSize - 1) / pageSize);
        page = Math.max(0, Math.min(requestedPage, pages - 1));
        capacity.setText(AnnouncementHistory.size() + " / " + AnnouncementHistory.limit());
        pageLabel.setText((page + 1) + " / " + pages);
        list.clearChildren();
        if(count == 0){
            list.add(Core.bundle.get(query.isEmpty() ? "ra2ann.history.empty" : "ra2ann.history.nomatch"))
                .wrap().growX().center().color(Color.lightGray).pad(24f);
        }
        int end = Math.min(count, (page + 1) * pageSize);
        for(int i = page * pageSize; i < end; i++){
            Entry entry = AnnouncementHistory.get(matches == null ? i : matches.get(i));
            list.table(Styles.black6, row -> buildRow(row, entry)).growX().padBottom(5f).row();
        }
        pane.setScrollY(0f);
        pane.updateVisualScroll();
    }

    private void buildRow(Table row, Entry entry){
        row.image(Tex.whiteui).color(Color.valueOf(EventFeedOverlay.accentHex(entry.colorKey))).width(4f).growY();
        row.table(body -> {
            body.table(header -> {
                header.add(clock.format(new Date(entry.time))).color(Color.lightGray).padRight(8f);
                String context = entry.map;
                if(entry.wave >= 0) context += "  " + Core.bundle.format("ra2ann.history.wave", entry.wave);
                if(!entry.source.isEmpty()) context += "  " + entry.source;
                header.add(context.trim()).wrap().growX().left().color(Color.lightGray);
                if(entry.hasPosition()){
                    String coords = World.toTile(entry.x) + ", " + World.toTile(entry.y);
                    header.button(coords, Icon.map, Styles.cleart, 18f, () -> {
                        if(!entry.canLocate() || control == null || control.input == null) return;
                        control.input.panCamera(new Vec2(entry.x, entry.y));
                        hide();
                    }).height(38f).disabled(b -> !entry.canLocate()).get().getLabel().setWrap(false);
                }
                header.button(Icon.copy, Styles.clearNonei, 20f, () -> {
                    Core.app.setClipboardText(entry.message);
                    ui.showInfoFade(Core.bundle.get("ra2ann.history.copied"), 2f);
                }).size(38f);
            }).growX().row();
            body.add(entry.message).wrap().left().growX().padBottom(8f);
        }).growX().padLeft(10f).padRight(6f);
    }
}
