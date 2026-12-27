package e.e.a;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Pure, Unicode-aware display policy for comment list rows. */
public final class CommentWrapRules {
    private final boolean wrap;
    private final boolean collapseRepetitions;
    private final int minimumRepeats;
    private final List<Pattern> exceptions;

    public CommentWrapRules(boolean wrap, boolean collapseRepetitions, int minimumRepeats, String regex) {
        this.wrap = wrap;
        this.collapseRepetitions = collapseRepetitions;
        this.minimumRepeats = Math.max(3, minimumRepeats);
        exceptions = compile(regex);
    }

    public static List<Pattern> compile(String source) throws PatternSyntaxException {
        List<Pattern> patterns = new ArrayList<>();
        if (source == null) return patterns;
        for (String line : source.split("\\r?\\n")) {
            if (!line.trim().isEmpty()) patterns.add(Pattern.compile(line));
        }
        return patterns;
    }

    public boolean singleLine(String text) {
        if (!wrap) return true;
        if (text == null || text.isEmpty()) return false;
        if (collapseRepetitions && repeated(text, minimumRepeats)) return true;
        long deadline = System.nanoTime() + 5_000_000L;
        for (Pattern pattern : exceptions) {
            try {
                if (pattern.matcher(new TimedText(text, deadline)).find()) return true;
            } catch (MatchTimeout | StackOverflowError ignored) {
                // Keep the full comment when a custom expression cannot finish.
                return false;
            }
        }
        return false;
    }

    public static boolean repeated(String text, int minimumRepeats) {
        int[] points = new int[text.length()];
        int length = 0;
        for (int index = 0; index < text.length();) {
            int point = text.codePointAt(index);
            index += Character.charCount(point);
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point)) points[length++] = point;
        }
        if (length < minimumRepeats) return false;
        if (repeatedPrefix(points, length, minimumRepeats)) return true;
        for (int left = 0, right = length - 1; left < right; left++, right--) {
            int point = points[left];
            points[left] = points[right];
            points[right] = point;
        }
        return repeatedPrefix(points, length, minimumRepeats);
    }

    private static boolean repeatedPrefix(int[] text, int length, int minimumRepeats) {
        int[] prefix = new int[length];
        for (int index = 1; index < length; index++) {
            int matched = prefix[index - 1];
            while (matched > 0 && text[index] != text[matched]) matched = prefix[matched - 1];
            if (text[index] == text[matched]) matched++;
            prefix[index] = matched;
            int span = index + 1;
            int period = span - matched;
            if (span % period == 0 && span / period >= minimumRepeats
                    && (long) span * 10 >= (long) length * 9) return true;
        }
        return false;
    }

    private static final class MatchTimeout extends RuntimeException {}

    private static final class TimedText implements CharSequence {
        private final String text;
        private final long deadline;
        TimedText(String text, long deadline) { this.text = text; this.deadline = deadline; }
        @Override public int length() { return text.length(); }
        @Override public char charAt(int index) {
            if (System.nanoTime() >= deadline) throw new MatchTimeout();
            return text.charAt(index);
        }
        @Override public CharSequence subSequence(int start, int end) {
            return new TimedText(text.substring(start, end), deadline);
        }
        @Override public String toString() { return text; }
    }
}
