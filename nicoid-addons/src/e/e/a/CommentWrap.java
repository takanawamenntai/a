package e.e.a;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.preference.CheckBoxPreference;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceGroup;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HeaderViewListAdapter;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.regex.PatternSyntaxException;

/** Comment rows share one setting snapshot and a bounded classification cache. */
public final class CommentWrap {
    private static final String SCREEN = "nicoid_comment_list_layout";
    private static final String WRAP = "nicoid_comment_list_wrap";
    private static final String REPEAT = "nicoid_comment_list_collapse_repeats";
    private static final String COUNT = "nicoid_comment_list_repeat_count";
    private static final String REGEX = "nicoid_comment_list_single_line_regex";
    private static final int BODY = 0x7f0801b4;
    private static final WeakHashMap<TextView, Object> models = new WeakHashMap<>();
    private static final WeakHashMap<Object, Boolean> expanded = new WeakHashMap<>();
    private static final WeakHashMap<ListView, Boolean> lists = new WeakHashMap<>();
    private static final LruCache<String, Boolean> cache = new LruCache<>(1024);
    private static SharedPreferences preferences;
    private static CommentWrapRules rules;
    private static final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> {
        if (WRAP.equals(key) || REPEAT.equals(key) || COUNT.equals(key) || REGEX.equals(key)) {
            new Handler(Looper.getMainLooper()).post(() -> {
                reload();
                for (ListView list : new ArrayList<>(lists.keySet())) {
                    ListAdapter adapter = list.getAdapter();
                    if (adapter instanceof HeaderViewListAdapter) {
                        adapter = ((HeaderViewListAdapter) adapter).getWrappedAdapter();
                    }
                    if (adapter instanceof BaseAdapter) ((BaseAdapter) adapter).notifyDataSetChanged();
                }
            });
        }
    };

    private CommentWrap() {}

    private static void initialize(Context context) {
        if (preferences != null) return;
        preferences = PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
        preferences.registerOnSharedPreferenceChangeListener(changed);
        reload();
    }

    private static void reload() {
        boolean wrap = preferences.getBoolean(WRAP, true);
        boolean repeats = preferences.getBoolean(REPEAT, true);
        int count = preferences.getInt(COUNT, 3);
        try {
            rules = new CommentWrapRules(wrap, repeats, count, preferences.getString(REGEX, ""));
        } catch (PatternSyntaxException | StackOverflowError error) {
            rules = new CommentWrapRules(wrap, repeats, count, "");
        }
        cache.evictAll();
    }

    public static void bindRow(View row, Object model) {
        View view = row.findViewById(BODY);
        if (view instanceof TextView) bind((TextView) view, model);
    }

    public static void bind(TextView body, Object model) {
        initialize(body.getContext());
        models.put(body, model);
        CharSequence content = body.getText();
        String text = content == null ? "" : content.toString();
        Boolean single = cache.get(text);
        if (single == null) {
            single = rules.singleLine(text);
            cache.put(text, single);
        }
        setLines(body, single && !expanded.containsKey(model));
    }

    public static void expand(View row) {
        View view = row.findViewById(BODY);
        if (!(view instanceof TextView)) return;
        TextView body = (TextView) view;
        Object model = models.get(body);
        if (model != null) expanded.put(model, Boolean.TRUE);
        setLines(body, false);
    }

    private static void setLines(TextView body, boolean single) {
        body.setSingleLine(single);
        body.setHorizontallyScrolling(false);
        body.setMaxLines(single ? 1 : Integer.MAX_VALUE);
        body.setEllipsize(single ? TextUtils.TruncateAt.END : null);
        body.requestLayout();
    }

    public static void track(Object fragment) {
        try {
            Object value = fragment.getClass().getField("f0").get(fragment);
            if (value instanceof ListView) lists.put((ListView) value, Boolean.TRUE);
        } catch (ReflectiveOperationException ignored) {
            // Binding and settings remain available if an unexpected fragment is passed.
        }
    }

    public static void settings(PreferenceActivity activity) {
        initialize(activity);
        if (activity.findPreference(SCREEN) != null) return;
        PreferenceGroup parent = activity.getPreferenceScreen();
        Preference commentGroup = activity.findPreference("comment");
        if (commentGroup instanceof PreferenceGroup) parent = (PreferenceGroup) commentGroup;
        if (parent == null) return;
        PreferenceScreen screen = activity.getPreferenceManager().createPreferenceScreen(activity);
        screen.setKey(SCREEN);
        screen.setTitle("コメント一覧の表示");
        screen.setSummary("全文の折り返し・繰り返しの自動判定・正規表現");
        parent.addPreference(screen);

        CheckBoxPreference wrap = new CheckBoxPreference(activity);
        wrap.setKey(WRAP);
        wrap.setTitle("コメントを自動で折り返す");
        wrap.setSummary("通常のコメントを初めから全文表示します");
        wrap.setDefaultValue(true);
        screen.addPreference(wrap);
        wrap.setChecked(preferences.getBoolean(WRAP, true));

        CheckBoxPreference repeat = new CheckBoxPreference(activity);
        repeat.setKey(REPEAT);
        repeat.setTitle("繰り返しコメントを1行表示");
        repeat.setSummary("同じ文字・語句が全体の90%以上を占める場合に自動で省略します");
        repeat.setDefaultValue(true);
        screen.addPreference(repeat);
        repeat.setChecked(preferences.getBoolean(REPEAT, true));
        repeat.setDependency(WRAP);

        Preference count = new Preference(activity);
        count.setKey(COUNT);
        count.setTitle("繰り返しの判定回数");
        count.setSummary(preferences.getInt(COUNT, 3) + "回以上");
        count.setOnPreferenceClickListener(preference -> {
            final int[] values = {3, 4, 5, 6, 8, 10};
            String[] labels = new String[values.length];
            int selected = 0;
            for (int index = 0; index < values.length; index++) {
                labels[index] = values[index] + "回以上";
                if (values[index] == preferences.getInt(COUNT, 3)) selected = index;
            }
            AlertDialog dialog = UiDialogs.builder(activity).setTitle("繰り返しの判定回数")
                .setSingleChoiceItems(labels, selected, (choice, index) -> {
                    preferences.edit().putInt(COUNT, values[index]).apply();
                    count.setSummary(labels[index]);
                    choice.dismiss();
                }).setNegativeButton("キャンセル", null).create();
            UiDialogs.show(dialog);
            return true;
        });
        screen.addPreference(count);
        count.setDependency(REPEAT);

        Preference regex = new Preference(activity);
        regex.setKey(REGEX);
        regex.setTitle("1行表示にする正規表現");
        updateRegexSummary(regex);
        regex.setOnPreferenceClickListener(preference -> {
            EditText input = new EditText(activity);
            input.setTag("nicoid-managed-input");
            input.setSingleLine(false);
            input.setMinLines(3);
            input.setMaxLines(10);
            input.setHint("1行に1つ。いずれかに一致したコメントを1行表示");
            input.setText(preferences.getString(REGEX, ""));
            AlertDialog dialog = UiDialogs.builder(activity).setTitle("1行表示にする正規表現")
                .setView(input).setPositiveButton("保存", null).setNegativeButton("キャンセル", null).create();
            UiDialogs.show(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                String value = input.getText().toString();
                try {
                    CommentWrapRules.compile(value);
                } catch (PatternSyntaxException | StackOverflowError error) {
                    input.setError("正規表現が正しくありません。入力を確認してください");
                    return;
                }
                preferences.edit().putString(REGEX, value).apply();
                updateRegexSummary(regex);
                dialog.dismiss();
            });
            return true;
        });
        screen.addPreference(regex);
        regex.setDependency(WRAP);
    }

    private static void updateRegexSummary(Preference preference) {
        int count = 0;
        for (String line : preferences.getString(REGEX, "").split("\\r?\\n")) {
            if (!line.trim().isEmpty()) count++;
        }
        preference.setSummary(count == 0 ? "未登録。1行に1つずつ指定できます" : count + "件の正規表現を登録済み");
    }
}
