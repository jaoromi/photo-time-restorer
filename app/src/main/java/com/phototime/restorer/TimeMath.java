package com.phototime.restorer;
import java.time.*;
import java.time.format.*;
import java.util.Locale;
final class TimeMath {
    static final DateTimeFormatter EXIF = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    static LocalDateTime exif(String text, String sub) {
        LocalDateTime t = LocalDateTime.parse(text.trim(), EXIF);
        if (sub != null && sub.trim().matches("[0-9]+")) {
            String n = (sub.trim()+"000000000").substring(0,9); t=t.withNano(Integer.parseInt(n));
        }
        return t;
    }
    static LocalDateTime correct(LocalDateTime t, long milliseconds) { return t.plus(Duration.ofMillis(milliseconds)); }
    static long offset(LocalDateTime recorded, LocalDateTime actual) { return Duration.between(recorded,actual).toMillis(); }
    static boolean matches(String actualModel, String expected, LocalDateTime t, LocalDate from, LocalDate to) {
        return actualModel != null && actualModel.trim().equalsIgnoreCase(expected.trim()) && !t.toLocalDate().isBefore(from) && !t.toLocalDate().isAfter(to);
    }
}
