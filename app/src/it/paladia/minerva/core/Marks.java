package it.paladia.minerva.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the marks of the register as numbers: "7+" is 7.25, "6½" is 6.5, "6/7" is 6.5. A judgment is not a number. */
public final class Marks {
    private static final Pattern NUMBER = Pattern.compile("^(\\d{1,2}(?:[.,]\\d+)?)\\s*(\\+|-|½|1/2)?$");
    private static final Pattern BETWEEN = Pattern.compile("^(\\d{1,2})\\s*/\\s*(\\d{1,2})$");
    private static final double MAX = 10;

    private Marks() {
    }

    /** The number behind a mark from 0 to 10, or null for a judgment such as "ottimo" or any other text. */
    public static Double parse(String mark) {
        String s = mark.trim();
        Matcher between = BETWEEN.matcher(s);
        if (between.matches()) return inRange((Integer.parseInt(between.group(1)) + Integer.parseInt(between.group(2))) / 2.0);
        Matcher number = NUMBER.matcher(s);
        if (!number.matches()) return null;
        double value = Double.parseDouble(number.group(1).replace(',', '.'));
        String sign = number.group(2);
        if (sign == null) return inRange(value);
        return inRange(value + (sign.equals("+") ? 0.25 : sign.equals("-") ? -0.25 : 0.5));
    }

    private static Double inRange(double value) {
        return value >= 0 && value <= MAX ? value : null;
    }
}
