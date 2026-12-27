package e.e.a;

import java.util.regex.PatternSyntaxException;

public final class CommentWrapRulesTest {
    private static int assertions;
    private static void check(boolean expected, boolean actual, String scenario) {
        assertions++;
        if (expected != actual) throw new AssertionError(scenario + ": expected " + expected);
    }
    public static void main(String[] args) {
        CommentWrapRules rules = new CommentWrapRules(true, true, 3, "");
        check(false, rules.singleLine("長い普通のコメントは全文を表示したいです"), "ordinary Japanese");
        check(true, rules.singleLine("ｗｗｗｗｗｗｗｗ"), "repeated character");
        check(true, rules.singleLine("すごいすごいすごい"), "unknown repeated word");
        check(true, rules.singleLine("ABCABCABC"), "unknown Latin phrase");
        check(true, rules.singleLine("初見です初見です初見です"), "unknown sentence");
        check(true, rules.singleLine("😀😀😀😀"), "supplementary Unicode character");
        check(true, rules.singleLine("👨‍👩‍👧👨‍👩‍👧👨‍👩‍👧"), "emoji sequence");
        check(true, rules.singleLine("すごい すごい\nすごい"), "whitespace inside repetition");
        check(true, rules.singleLine("すごいすごいすごい！"), "90 percent repeated prefix");
        check(true, rules.singleLine("！すごいすごいすごい"), "90 percent repeated suffix");
        check(false, rules.singleLine("すごいすごい"), "only two repeats");
        check(false, rules.singleLine("これはすごいすごいすごい動画ですね"), "ordinary prose around repeats");
        check(false, rules.singleLine("      \n\t"), "only whitespace");
        check(false, rules.singleLine(""), "empty");
        check(false, rules.singleLine(null), "null");
        check(false, new CommentWrapRules(true, false, 3, "").singleLine("草草草草"), "repeat detection disabled");
        check(true, new CommentWrapRules(false, true, 3, "").singleLine("普通の文"), "wrapping disabled");
        check(false, new CommentWrapRules(true, true, 5, "").singleLine("草草草草"), "higher threshold");
        check(true, new CommentWrapRules(true, true, 5, "").singleLine("草草草草草"), "higher threshold reached");
        CommentWrapRules regex = new CommentWrapRules(true, false, 3, "^広告\\d+$\n^テスト$");
        check(true, regex.singleLine("広告123"), "first regex alternative");
        check(true, regex.singleLine("テスト"), "second regex alternative");
        check(false, regex.singleLine("テストの感想"), "anchors are respected");
        check(true, new CommentWrapRules(true, false, 3, "感想").singleLine("これは感想です"), "partial regex matching");
        boolean invalid = false;
        try { CommentWrapRules.compile("["); } catch (PatternSyntaxException expected) { invalid = true; }
        check(true, invalid, "invalid regex rejected");
        String many = new String(new char[100000]).replace('\0', 'a');
        long start = System.nanoTime();
        check(true, rules.singleLine(many), "long repetition");
        String different = many + "終わりの感想";
        check(true, rules.singleLine(different), "long mostly repeated string");
        String adversarial = new String(new char[1500]).replace('\0', 'a') + "!";
        check(false, new CommentWrapRules(true, false, 3, "(a+)+$").singleLine(adversarial), "regex timeout defaults to full text");
        if (System.nanoTime() - start > 2_000_000_000L) throw new AssertionError("classification too slow");
        System.out.println("Comment wrapping policy: " + assertions + " assertions passed");
    }
}
