package app.geardisplay;

/** Plain-Java check of the gear decoding; the first three frames were captured from an X2 Max. */
public class GearTest {
    public static void main(String[] args) {
        gear("D9 06 17 05 01 FC", 5, 1);
        gear("D9 06 17 08 05 03", 8, 5);
        gear("D9 06 17 08 02 00", 8, 2);
        gear("D9 06 17 08 FF FD", 8, -1);
        gear("D9 06 17 05 FB F6", 5, -5);
        gear("D9 06 17 0C F1 F3", 12, -15);
        gear("D9 06 17 0C 0A 0C", 12, 10);
        check("bad checksum", Gear.parse(bytes("D9 06 17 08 05 04")) == null);
        check("other command", Gear.parse(bytes("D9 05 16 01 F5")) == null);
        check("too short", Gear.parse(bytes("D9 06 17")) == null);
        int[] l = Gear.defaultLimits(12);
        check("labels", Gear.label(-15, l, false).equals("\u221215") && Gear.label(10, l, false).equals("+10")
                && Gear.label(0, l, false).equals("0"));
        check("from one", Gear.label(-15, l, true).equals("1") && Gear.label(10, l, true).equals("26"));
        // C8 matches the published 8% example; the others follow the same checksum rule.
        check("set 5%", java.util.Arrays.equals(Gear.setStepCommand(5), bytes("A5 05 16 05 C5")));
        check("set 8%", java.util.Arrays.equals(Gear.setStepCommand(8), bytes("A5 05 16 08 C8")));
        check("set 12%", java.util.Arrays.equals(Gear.setStepCommand(12), bytes("A5 05 16 0C CC")));
        boolean refused = false;
        try { Gear.setStepCommand(10); } catch (IllegalArgumentException e) { refused = true; }
        check("other steps refused", refused);
        for (int g = -15; g <= 10; g++) {
            int shown = g + 16;                 // as numbered from 1 to 26
            int want = shown == 1 || shown == 26 ? 0 : Math.min(shown - 1, 26 - shown);
            check("gears left at " + shown, Gear.gearsLeft(g, l) == want);
        }
        System.out.println("All gear checks passed");
    }

    private static void gear(String hex, int step, int number) {
        Gear g = Gear.parse(bytes(hex));
        check(hex, g != null && g.step == step && g.number == number);
    }

    private static void check(String name, boolean ok) {
        if (!ok) throw new AssertionError(name);
    }

    private static byte[] bytes(String hex) {
        String[] parts = hex.split(" ");
        byte[] b = new byte[parts.length];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(parts[i], 16);
        return b;
    }
}
