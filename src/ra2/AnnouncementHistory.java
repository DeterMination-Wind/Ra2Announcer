package ra2;

import arc.Core;
import arc.math.Mathf;
import arc.struct.Queue;
import arc.util.Strings;
import arc.util.Time;

import static mindustry.Vars.state;

/** 本次客户端运行的播报快照。独立于短时卡片,不持有地图、单位或 UI 对象。 */
final class AnnouncementHistory{
    private static final String limitKey = "ra2ann-history-limit";
    private static final Queue<Entry> entries = new Queue<>();
    private static int round;

    private AnnouncementHistory(){
    }

    static void nextRound(){
        // 即使重开同一张图,旧记录也不能再移动当前镜头。
        round++;
    }

    static void record(String message, float x, float y, String colorKey, EventFeedOverlay.Source source){
        entries.addFirst(new Entry(message, x, y, colorKey, source == null ? "" : source.text));
        trim();
    }

    static int limit(){
        return Mathf.clamp(Core.settings.getInt(limitKey, 500), 1, 9999);
    }

    static void setLimit(int value){
        Core.settings.put(limitKey, Mathf.clamp(value, 1, 9999));
        trim();
    }

    private static void trim(){
        int limit = limit();
        while(entries.size > limit) entries.removeLast();
    }

    static void clear(){
        entries.clear();
    }

    static int size(){
        return entries.size;
    }

    static Entry get(int index){
        return entries.get(index);
    }

    static final class Entry{
        final long time = Time.millis();
        final int roundId = round;
        final String map = state.map == null ? "" : state.map.plainName();
        final int wave = state.rules.waves ? state.wave : -1;
        final String message, source, colorKey;
        final float x, y;

        private Entry(String message, float x, float y, String colorKey, String source){
            this.message = message;
            this.source = source;
            this.colorKey = colorKey;
            this.x = x;
            this.y = y;
        }

        boolean matches(String query){
            return Strings.matches(query, message) || Strings.matches(query, source) || Strings.matches(query, map);
        }

        boolean hasPosition(){
            return Float.isFinite(x) && Float.isFinite(y);
        }

        boolean canLocate(){
            return hasPosition() && roundId == round && state.isGame();
        }
    }
}
