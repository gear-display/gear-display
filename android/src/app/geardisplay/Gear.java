package app.geardisplay;

/** One gear report from the trainer: D9 06 17 (step %) (gear, signed) (checksum). */
final class Gear {
    final int step;
    final int number;

    Gear(int step, int number) {
        this.step = step;
        this.number = number;
    }

    /** Returns null for anything that is not a valid gear report. */
    static Gear parse(byte[] b) {
        if (b.length < 6 || b[0] != (byte) 0xD9 || b[2] != 0x17) return null;
        if ((byte) (b[0] + b[1] + b[2] + b[3] + b[4]) != b[5]) return null;
        return new Gear(b[3] & 0xFF, b[4]);
    }

    /** The command that sets the step size: A5 05 16 (step %) (checksum). Only the trainer's own modes are allowed. */
    static byte[] setStepCommand(int step) {
        if (step != 5 && step != 8 && step != 12) throw new IllegalArgumentException("step " + step);
        return new byte[]{(byte) 0xA5, 0x05, 0x16, (byte) step, (byte) (0xA5 + 0x05 + 0x16 + step)};
    }

    /** Lowest and highest gear for a step size, or null if the step size is unknown. */
    static int[] defaultLimits(int step) {
        switch (step) {
            case 5: return new int[]{-35, 25};
            case 8: return new int[]{-20, 15};
            case 12: return new int[]{-15, 10};
            default: return null;
        }
    }

    /** How many more shifts there are before the nearer end; 0 at the easiest or hardest gear. */
    static int gearsLeft(int number, int[] limits) {
        return Math.max(0, Math.min(number - limits[0], limits[1] - number));
    }

    static String label(int number, int[] limits, boolean fromOne) {
        if (fromOne && limits != null) return String.valueOf(number - limits[0] + 1);
        return number > 0 ? "+" + number : number < 0 ? "\u2212" + -number : "0";
    }
}
