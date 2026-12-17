import com.qianli.wallpaper.night.NightPlan;
import com.qianli.wallpaper.data.InteractionSettings;
import java.time.*;

// java -cp <compiled Kotlin classes>;<kotlin-stdlib> checks/NightCheck.java
class NightCheck {
    static int checks;
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
    public static void main(String[] args) {
        var plan = NightPlan.INSTANCE;
        var prefs = new InteractionSettings();
        check(prefs.getMoonLevel()==60 && !prefs.getNightMooring(), "defaults");
        check(plan.caption(1424)==null && "夜深宜眠".equals(plan.caption(1425)), "23:45");
        check("夜深宜眠".equals(plan.caption(1439)), "23:59");
        check("且听江眠".equals(plan.caption(0)) && "且听江眠".equals(plan.caption(389)), "overnight");
        check(plan.caption(390)==null, "06:30");
        check(plan.quiet(23.5f)==0 && plan.quiet(23.75f)==.5f && plan.quiet(0f)==1, "fade in");
        check(plan.quiet(6f)==1 && plan.quiet(6.25f)==.5f && plan.quiet(6.5f)==0, "fade out");
        for(int minute=0; minute<1440; minute++) {
            check(plan.current(0,minute) == (minute<5), "late trigger "+minute);
            check(plan.current(1435,minute)==(minute==1435), "5 minute notice");
            check(plan.current(1439,minute)==(minute==1439), "1 minute notice");
            check((plan.caption(minute)!=null)==(minute>=1425 || minute<390), "caption");
        }
        for (String tz : new String[]{"Asia/Shanghai","Europe/Berlin","America/New_York"}) {
            ZoneId zone=ZoneId.of(tz);
            for(String date : new String[]{"2026-12-31","2026-12-16","2027-03-13","2027-11-06","2027-03-27"}) {
                var now = LocalDate.parse(date).atTime(23,59,59).atZone(zone);
                for(int event:plan.getDaily()) {
                    var due = plan.next(now,event);
                    check(due.isAfter(now) && plan.minute(due)==event,"next time "+due);
                    check(due.toLocalDate().equals(now.toLocalDate().plusDays(1)),"rollover "+due);
                    check(plan.next(due,event).toLocalDate().equals(due.toLocalDate().plusDays(1)), "duplicate "+due);
                }
            }
        }
        System.out.println("PASS "+checks+" night checks");
    }
}
