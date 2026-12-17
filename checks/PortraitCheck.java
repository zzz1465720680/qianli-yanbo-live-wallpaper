// Run with JDK 17 on the compiled debug classes and Kotlin stdlib. No emulator required.
import com.qianli.wallpaper.data.EnvState;
import com.qianli.wallpaper.gl.PortraitMotion;
import com.qianli.wallpaper.gl.PortraitMotion.Crop;
import com.qianli.wallpaper.gl.PortraitMotion.Pose;

class PortraitCheck {
    static final float ART = 2960f / 2712;
    static int checks;
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        ++checks;
    }
    static float onScreen(Crop c, float x) { return 0.5f + (x - c.getX()) / c.getWidth(); }

    public static void main(String[] args) {
        var swipe = PortraitMotion.Companion;
        for (int w : new int[]{720, 1080, 1220, 1440}) {
            float slop = w * .02f;
            check(swipe.drag(0, -w * .6f, w) > swipe.drag(0, -w * .2f, w), "long drags stall");
            check(swipe.drag(0, w, w) == 0 && swipe.drag(1, -w, w) == 1, "edge overrun");
            check(swipe.release(0, -slop, 0, w, slop) == 0, "tap changed the page");
            check(swipe.release(1, 2*slop, 0, w, slop) == 1, "short drag");
            check(swipe.release(0, -2*slop, -w, w, slop) == 1, "fast left flick");
            check(swipe.release(1, 2*slop, w, w, slop) == 0, "fast right flick");
            check(swipe.release(0, -2*slop, w, w, slop) == 0, "reversed flick");
            check(swipe.release(0, -w*.3f, 0, w, slop) == 1, "slow drag");
        }
        for (float ar : new float[]{1220f/2712, 9f/16, 9f/19.5f, 9f/21}) {
            for (float zoom : new float[]{0,1}) for(float tilt : new float[]{-1,0,1}) {
                var lock = new Pose(0,0,false).crop(ar, ART, zoom, tilt, 0);
                var left = new Pose(0,1,false).crop(ar, ART, zoom, tilt, 0);
                var right = new Pose(1,1,false).crop(ar, ART, zoom, tilt, 0);
                check(onScreen(lock,.455f) > .13f && onScreen(lock,.680f) < .87f, "pine or roof cut off");
                check(onScreen(left,.158f) > .10f && onScreen(left,.246f) < .468f, "boat hits screen edge or page dots");
                check(onScreen(right,.605f) > .05f && onScreen(right,.93f) < 1f, "pavilion or pagoda cut off");
                for(Crop c : new Crop[]{lock,left,right}) {
                    check(c.getX() >= c.getWidth()/2 && c.getX()+c.getWidth()/2 <= 1.00001f, "texture overrun");
                    check(c.getY()+c.getHeight()/2 <= 1.00001f, "bottom stretch");
                    check(Math.abs(c.u(.31f) - c.u(.17f) - .14f*c.getWidth()) < 1e-5, "tap mapping");
                    check(Math.abs(c.v(.9f) - c.v(.8f) - .10f*c.getHeight()) < 1e-5, "tap height");
                }
            }
        }
        for(int hz : new int[]{30,60,90,120}) for(int side : new int[]{0,1}) {
            var m = new PortraitMotion();
            m.move(side,true,false);
            m.setLock(true,true);
            Pose pose = m.advance(1f/hz);
            check(pose.getScroll()==.5f && pose.getHome()==0, "off-centre on wake");
            m.setLock(false,false);
            for(int i=0;i<hz;i++) {
                Pose next = m.advance(1f/hz);
                check(next.getHome() >= pose.getHome() && next.getHome() <= 1f, "unlock overshoot");
                pose=next;
            }
            check(pose.getHome()==1 && pose.getScroll()==side && !pose.getMoving(), "wrong home page");
            m.move(1-side,false,true);
            for(int i=0;i<hz/2;i++){
                Pose next = m.advance(1f/hz);
                check(Math.abs(next.getPage()-side)>=Math.abs(pose.getPage()-side), "settle reversed");
                pose=next;
            }
            check(!pose.getMoving() && pose.getPage()==1-side,"failed to settle");
            m.move(.28f,true,false);
            check(m.advance(.016f).getPage()==.28f, "native offset lag");
        }
        var state = new EnvState();
        check(state.nightFactor(0f)==1f && state.nightFactor(12f)==0f && state.nightFactor(23f)==1f, "solar palette");
        System.out.println("PASS " + checks + " portrait, gesture, unlock and solar checks");
    }
}
