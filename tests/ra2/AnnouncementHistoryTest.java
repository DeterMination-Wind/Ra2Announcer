package ra2;

import arc.Core;
import arc.mock.MockSettings;
import arc.struct.StringMap;
import mindustry.core.GameState;
import mindustry.maps.Map;

import static mindustry.Vars.state;

/** Exercises the actual report entry point without a HUD, audio backend or MindustryX. */
public final class AnnouncementHistoryTest{
    public static void main(String[] args){
        Core.settings = new MockSettings();
        Core.settings.put("ra2ann-ui-enabled", false);
        Core.settings.put("ra2ann-marker-enabled", false);
        Core.settings.put("ra2ann-toast-mode", 0);
        Core.settings.put("maxMsgRecorded", 2);
        state = new GameState();
        state.set(GameState.State.playing);
        state.map = new Map(null, 100, 100, StringMap.of("name", "[red]Coast[]"), true);
        state.rules.waves = true;
        state.wave = 7;

        check(AnnouncementHistory.limit() == 500, "Independent default capacity");
        report(" ", 0);
        Core.settings.put("ra2ann-enabled", false);
        report("disabled", 0);
        Core.settings.put("ra2ann-enabled", true);
        check(AnnouncementHistory.size() == 0, "Disabled and blank reports");

        report("Same alert", 8);
        report("Same alert", 16);
        check(AnnouncementHistory.size() == 2, "Duplicate reports must stay separate");
        var older = AnnouncementHistory.get(1);
        check(older.x == 8 && AnnouncementHistory.get(0).x == 16, "Newest first with original positions");
        check(older.canLocate() && older.matches("alert") && older.matches("blue") && older.matches("COAST"), "Location and search");
        state.wave++;
        state.map.tags.put("name", "Other");
        AnnouncementHistory.nextRound();
        EventFeedOverlay.clear();
        check(AnnouncementHistory.size() == 2 && !older.canLocate(), "Keep reports but invalidate old coordinates");
        check(older.wave == 7 && older.map.equals("Coast") && older.source.equals("Blue"), "Immutable metadata");
        EventFeedOverlay.show("Objective", Float.NaN, Float.NaN, null, null, null);
        check(!AnnouncementHistory.get(0).canLocate(), "No coordinates");

        for(int i = 0; i < 600; i++) report("Alert " + i, i);
        check(AnnouncementHistory.size() == 500 && AnnouncementHistory.get(499).x == 100, "Evict oldest");
        AnnouncementHistory.setLimit(2);
        check(AnnouncementHistory.size() == 2 && AnnouncementHistory.get(1).x == 598, "Shrink immediately");
        AnnouncementHistory.setLimit(0);
        report("Last", 42);
        check(AnnouncementHistory.size() == 1 && AnnouncementHistory.get(0).x == 42, "Minimum limit");
        AnnouncementHistory.setLimit(10000);
        check(AnnouncementHistory.limit() == 9999 && Core.settings.getInt("maxMsgRecorded") == 2, "Maximum and isolated settings");
        AnnouncementHistory.clear();
        check(AnnouncementHistory.size() == 0, "Clear history");
    }

    private static void report(String text, float x){
        EventFeedOverlay.show(text, x, 0f, null, null, "ra2ann-wave-color", "[blue]Blue[]");
    }

    private static void check(boolean condition, String message){
        if(!condition) throw new AssertionError(message);
    }
}
