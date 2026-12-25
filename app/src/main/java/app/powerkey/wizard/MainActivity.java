package app.powerkey.wizard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 电源键唤醒助手向导：把国产手机被原厂助手占用的长按电源键，
 * 改成快捷唤醒用户自己选的第三方数字助理。
 * Screen 0 picks the target assistant; steps 1-4 chain the settings pages.
 */
public class MainActivity extends Activity {

    private static final int TOTAL_STEPS = 4; // plus picker screen 0
    private static final int REQ_NOTIFICATIONS = 1002;

    /**
     * Display names / sort order for well-known assistants.
     * Only used when the app actually exposes a VoiceInteractionService;
     * being listed here never makes an app selectable on its own
     * （豆包、DeepSeek、Kimi、通义等不支持设为数字助理，不在此列）.
     */
    private static final String[][] KNOWN_ASSISTANTS = {
            {"com.facebook.aura", "Muse"},
            {"com.openai.chatgpt", "ChatGPT"},
            {"com.google.android.apps.bard", "Gemini"},
            {"ai.perplexity.app.android", "Perplexity"},
            {"io.github.ccch1mneyyy.dsh_app", "DSH Go"},
    };

    private final OemProfiles.Oem oem = OemProfiles.detect();
    private SharedPreferences prefs;
    private int step = 0;
    private boolean finished = false;

    // palette (light / dark by system night mode)
    private boolean dark;
    private int cBg, cSurface, cInk, cMuted, cAccent, cAccentSoft, cBorder, cSuccess;

    private LinearLayout content;
    private LinearLayout dots;
    private TextView stepLabel;
    private Button prevButton, nextButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("wizard", MODE_PRIVATE);
        step = prefs.getInt("step", 0);
        int schema = prefs.getInt("step_schema", 1);
        if (schema < 2) {
            if (step >= 5) step = 6; // v10 verify -> v11 verify
            schema = 2;
        }
        if (schema < 3) {
            // v12: old step 1 merged into step 2; everything shifts down one
            if (step >= 2) step = step - 1;
            schema = 3;
        }
        if (schema < 4) {
            // v13: steps 1+2 merged into step 1; later steps shift down one
            if (step >= 2) step = step - 1;
            schema = 4;
        }
        if (schema < 5) {
            // v14: lock step removed; old lock (3) and verify (4) -> verify (3)
            if (step >= 3) step = 3;
            schema = 5;
        }
        if (schema < 6) {
            // v19: old step 1 split into steps 1+2; permission/verify shift up
            if (step >= 2) step = step + 1;
            prefs.edit().putInt("step_schema", 6).apply();
        }
        step = Math.max(0, Math.min(TOTAL_STEPS, step));
        int requested = getIntent().getIntExtra(BootReceiver.EXTRA_STEP, 0);
        if (requested >= 1 && requested <= TOTAL_STEPS) step = requested;
        initPalette();
        buildUi();
        render();
        requestNotificationPermissionIfNeeded();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        int requested = intent.getIntExtra(BootReceiver.EXTRA_STEP, 0);
        if (requested >= 1 && requested <= TOTAL_STEPS) {
            step = requested;
            finished = false;
            render();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (content != null && !finished) render();
    }

    // ------------------------------------------------------------- palette

    private void initPalette() {
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            cBg = 0xFF0F1115; cSurface = 0xFF1A1E26; cInk = 0xFFF3F4F6;
            cMuted = 0xFF9CA3AF; cAccent = 0xFF818CF8; cAccentSoft = 0xFF262B45;
            cBorder = 0xFF2A2F3A; cSuccess = 0xFF34D399;
        } else {
            cBg = 0xFFF6F7F9; cSurface = 0xFFFFFFFF; cInk = 0xFF14181D;
            cMuted = 0xFF6B7280; cAccent = 0xFF4F46E5; cAccentSoft = 0xFFEEF0FE;
            cBorder = 0xFFE5E7EB; cSuccess = 0xFF059669;
        }
        getWindow().setStatusBarColor(cBg);
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(24), dp(28), dp(24), dp(8));
        TextView appName = text("电源键唤醒助手", 15, true, cInk);
        header.addView(appName);
        TextView device = text(deviceLine(), 12, false, cMuted);
        device.setPadding(0, dp(3), 0, 0);
        header.addView(device);

        LinearLayout progressRow = new LinearLayout(this);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progressRow.setPadding(0, dp(18), 0, 0);
        dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.addView(dots);
        stepLabel = text("", 12, false, cMuted);
        stepLabel.setPadding(dp(10), 0, 0, 0);
        progressRow.addView(stepLabel);
        header.addView(progressRow);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(16), dp(24), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(dp(24), dp(12), dp(24), dp(24));
        prevButton = ghostButton("上一步");
        nextButton = primaryButton("下一步");
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(0, dp(54), 1f);
        prevLp.setMargins(0, 0, dp(10), 0);
        bottom.addView(prevButton, prevLp);
        bottom.addView(nextButton, new LinearLayout.LayoutParams(0, dp(54), 1.6f));
        prevButton.setOnClickListener(v -> { if (step > 0) { step--; render(); } });
        nextButton.setOnClickListener(v -> {
            if (finished) { finished = false; step = 0; render(); return; }
            if (step < TOTAL_STEPS) { step++; render(); }
            else { finished = true; render(); }
        });
        root.addView(bottom);
        setContentView(root);
    }

    private void render() {
        prefs.edit().putInt("step", step).apply();
        content.removeAllViews();
        renderProgress();
        if (finished) { renderDone(); return; }
        prevButton.setVisibility(step == 0 ? View.GONE : View.VISIBLE);
        nextButton.setText(step == TOTAL_STEPS ? "能唤醒了" : "下一步");
        switch (step) {
            case 0: renderPicker(); break;
            case 1: renderStep1(); break;
            case 2: renderStep2(); break;
            case 3: renderStep3(); break;
            case 4: renderStep4(); break;
        }
    }

    private void renderProgress() {
        dots.removeAllViews();
        for (int i = 0; i <= TOTAL_STEPS; i++) {
            View dot = new View(this);
            boolean active = finished || i <= step;
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(3));
            g.setColor(active ? cAccent : cBorder);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    i == step && !finished ? dp(22) : dp(8), dp(6));
            lp.setMargins(0, 0, dp(5), 0);
            dots.addView(dot, lp);
        }
        stepLabel.setText(finished ? "完成"
                : step == 0 ? "选助手" : "第 " + step + " / " + TOTAL_STEPS + " 步");
    }

    // -------------------------------------------------------------- screens

    private void renderPicker() {
        content.addView(title("长按电源键\n唤醒哪个助手？"));
        content.addView(subtitle("只列出支持设为数字助理的应用，选一个接下来按它设置。"));
        List<String[]> assistants = installedAssistants();
        if (assistants.isEmpty()) {
            content.addView(cardText(rich(
                    "没检测到支持设为数字助理的应用。先装一个支持的助手应用"
                            + "（如 Muse、ChatGPT、Gemini），再回来选。")));
            return;
        }
        String selected = prefs.getString("assistant_pkg", null);
        if (selected == null || !containsPkg(assistants, selected)) {
            selected = assistants.get(0)[0];
            saveAssistant(assistants.get(0));
        }
        for (String[] a : assistants) {
            content.addView(assistantCard(a, a[0].equals(selected)));
        }
    }

    private View assistantCard(String[] assistant, boolean selected) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundRect(selected ? cAccentSoft : cSurface,
                selected ? cAccent : cBorder, selected ? 2 : 1, 18));
        if (!dark) card.setElevation(dp(1));

        ImageView icon = new ImageView(this);
        try {
            Drawable d = getPackageManager().getApplicationIcon(assistant[0]);
            icon.setImageDrawable(d);
        } catch (PackageManager.NameNotFoundException ignored) { }
        card.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, 0, 0);
        texts.addView(text(assistant[1], 17, true, cInk));
        TextView pkg = text(assistant[0], 12, false, cMuted);
        pkg.setPadding(0, dp(2), 0, 0);
        texts.addView(pkg);
        card.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView mark = text(selected ? "●" : "○", 18, false,
                selected ? cAccent : cBorder);
        card.addView(mark);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(lp);
        card.setOnClickListener(v -> { saveAssistant(assistant); render(); });
        return card;
    }

    private void renderStep1() {
        content.addView(title("默认数字助理\n选 " + assistantName()));
        content.addView(cardText(rich(
                "打开「默认应用」列表，点「数字助理应用」，"
                        + "选 **" + assistantName() + "**。")));
        content.addView(actionButton("打开「默认应用」列表",
                v -> openDefaultApps()));
    }

    private void renderStep2() {
        content.addView(title("长按电源按钮\n勾选「数字助理」"));
        content.addView(cardText(rich(
                "打开「按住电源按钮」页，**勾选**「数字助理」，"
                        + "长按时长滑杆放**偏短处**。")));
        content.addView(actionButton("打开「按住电源按钮」页",
                v -> openStep2Page()));
        Button fallback = ghostButton("打不开？看兜底办法");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        lp.setMargins(0, dp(10), 0, 0);
        content.addView(fallback, lp);
        fallback.setOnClickListener(v -> showFallback());
    }

    private void renderStep3() {
        String name = assistantName();
        content.addView(title("打开 " + name + " 的\n「后台弹出界面」"));
        content.addView(cardText(rich(
                "打开 " + name + " 的应用详情，找到**「后台弹出界面」**，**打开**它。")));
        TextView note = text(
                "还不行的话，再打开自启动、锁屏显示，省电策略选无限制。",
                13, false, cMuted);
        note.setPadding(dp(4), dp(12), dp(4), 0);
        content.addView(note);
        content.addView(actionButton("打开 " + name + " 应用详情",
                v -> openAssistantDetails()));
    }

    private void renderStep4() {
        String name = assistantName();
        content.addView(title("试一下"));
        content.addView(cardText(rich(
                "回桌面，**长按电源键**约半秒到一秒再松手，" + name + " 弹出即完成。")));
        content.addView(cardText(rich(
                "**没成功？**\n"
                        + "· 弹出原厂助手 → 检查原厂助手的电源键唤醒是否关闭\n"
                        + "· 弹出关机菜单 → 回第 2 步勾「数字助理」\n"
                        + "· 完全没反应 → 默认数字助理先选「无」，等几秒再选回 " + name
                        + "；并检查第 3 步「后台弹出界面」\n"
                        + "· 仍唤醒不了 → 再给 " + name + " 打开**「自启动」**、**「锁屏显示」**，"
                        + "省电策略选**「无限制」**；或在最近任务里下拉加锁\n"
                        + "· 重启后失效 → 开机提醒会带你直达第 2 步重设")));
        Button back = ghostButton("回到第 2 步重设");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        content.addView(back, lp);
        back.setOnClickListener(v -> { step = 2; render(); });
        content.addView(probeLink());
    }

    private void renderDone() {
        prevButton.setVisibility(View.GONE);
        nextButton.setText("重新走一遍");
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setPadding(0, dp(48), 0, 0);
        TextView check = text("✓", 40, true, Color.WHITE);
        check.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(cSuccess);
        check.setBackground(circle);
        wrap.addView(check, new LinearLayout.LayoutParams(dp(84), dp(84)));
        TextView t = title("搞定了");
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(24), 0, 0);
        wrap.addView(t);
        TextView s = subtitle("以后长按电源键，就能直接唤醒 " + assistantName() + "。");
        s.setGravity(Gravity.CENTER);
        wrap.addView(s);
        content.addView(wrap);
        content.addView(probeLink());
    }

    private View probeLink() {
        TextView link = text("反馈兼容问题（探测本机设置页面）", 13, false, cMuted);
        link.setGravity(Gravity.CENTER);
        link.setPadding(0, dp(28), 0, 0);
        link.setOnClickListener(v -> showProbe());
        return link;
    }

    // --------------------------------------------------------------- actions

    private void openDefaultApps() {
        // Verified on HyperOS: lands on the 默认应用 list (数字助理应用 row).
        if (tryStart(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) return;
        if (tryStart(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))) return;
        if (tryStart(new Intent(Settings.ACTION_SETTINGS))) return;
        toast("打不开系统设置，请手动打开「设置 → 应用设置 → 默认应用设置」");
    }

    private void openStep2Page() {
        if (tryComponents(OemProfiles.step2Components(oem))) return;
        if (oem == OemProfiles.Oem.XIAOMI) { showFallback(); return; }
        tryStart(new Intent(Settings.ACTION_SETTINGS));
    }

    private void showFallback() {
        new AlertDialog.Builder(this)
                .setTitle("兜底办法")
                .setMessage("本机没能直达隐藏页。装开源的活动启动器（Activity Launcher，"
                        + "F-Droid 或应用商店搜），打开后搜「设置建议」，展开点「电源菜单」"
                        + "相关条目，进入「按住电源按钮」页勾选「数字助理」。")
                .setPositiveButton("知道了", null)
                .setNeutralButton("探测本机页面", (d, w) -> showProbe())
                .show();
    }

    private void openAssistantDetails() {
        String pkg = prefs.getString("assistant_pkg", null);
        if (pkg == null || !isInstalled(pkg)) {
            toast("未检测到 " + assistantName() + "，请先安装");
            return;
        }
        tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + pkg)));
    }

    // ------------------------------------------------------------- assistants

    /**
     * Installed apps that can actually be set as the default digital
     * assistant: only those exposing a VoiceInteractionService guarded by
     * BIND_VOICE_INTERACTION (the system requirement for the assistant
     * role). Apps without one （如豆包） are never listed, even if installed.
     */
    private List<String[]> installedAssistants() {
        Map<String, String> capable = new LinkedHashMap<>();
        PackageManager pm = getPackageManager();
        Intent voice = new Intent("android.service.voice.VoiceInteractionService");
        for (ResolveInfo ri : pm.queryIntentServices(voice, PackageManager.GET_META_DATA)) {
            if (ri.serviceInfo == null) continue;
            if (!"android.permission.BIND_VOICE_INTERACTION"
                    .equals(ri.serviceInfo.permission)) continue;
            String pkg = ri.serviceInfo.packageName;
            if (pkg.equals(getPackageName()) || capable.containsKey(pkg)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                capable.put(pkg, String.valueOf(pm.getApplicationLabel(ai)));
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        // Well-known names first (nicer label + order), then the rest.
        Map<String, String> found = new LinkedHashMap<>();
        for (String[] known : KNOWN_ASSISTANTS) {
            if (capable.containsKey(known[0])) found.put(known[0], known[1]);
        }
        for (Map.Entry<String, String> e : capable.entrySet()) {
            if (!found.containsKey(e.getKey())) found.put(e.getKey(), e.getValue());
        }
        List<String[]> out = new ArrayList<>();
        for (Map.Entry<String, String> e : found.entrySet()) {
            out.add(new String[]{e.getKey(), e.getValue()});
        }
        return out;
    }

    private boolean containsPkg(List<String[]> list, String pkg) {
        for (String[] a : list) if (a[0].equals(pkg)) return true;
        return false;
    }

    private void saveAssistant(String[] assistant) {
        prefs.edit().putString("assistant_pkg", assistant[0])
                .putString("assistant_name", assistant[1]).apply();
    }

    private String assistantName() {
        return prefs.getString("assistant_name", "你的助手");
    }

    private String currentAssistantPackage() {
        String value = Settings.Secure.getString(getContentResolver(), "assistant");
        if (TextUtils.isEmpty(value)) return null;
        ComponentName cn = ComponentName.unflattenFromString(value);
        return cn != null ? cn.getPackageName() : value;
    }

    // ----------------------------------------------------------------- probe

    private void showProbe() {
        String report = probeReport();
        new AlertDialog.Builder(this)
                .setTitle("探测结果")
                .setMessage(report)
                .setPositiveButton("复制结果", (d, w) -> {
                    ClipboardManager cm =
                            (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("probe", report));
                        toast("已复制，可粘贴到反馈里");
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private String probeReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("品牌判定：").append(OemProfiles.displayName(oem)).append('\n');
        sb.append("Android：").append(Build.VERSION.RELEASE)
                .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("所选助手：").append(assistantName())
                .append(" (").append(prefs.getString("assistant_pkg", "未选")).append(")\n");
        sb.append("当前默认助理：").append(currentAssistantPackage()).append("\n\n");
        sb.append("存在的设置页面组件：\n");
        PackageManager pm = getPackageManager();
        int found = 0;
        for (String candidate : OemProfiles.allProbeComponents()) {
            String[] parts = candidate.split("/", 2);
            try {
                pm.getActivityInfo(new ComponentName(parts[0], parts[1]), 0);
                sb.append("✓ ").append(candidate).append('\n');
                found++;
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        if (found == 0) sb.append("（候选列表中无一存在）\n");
        return sb.toString();
    }

    // ------------------------------------------------------------ components

    private TextView title(String s) {
        TextView tv = text(s, 28, true, cInk);
        tv.setLineSpacing(0, 1.25f);
        tv.setPadding(0, dp(8), 0, dp(14));
        return tv;
    }

    private TextView subtitle(String s) {
        TextView tv = text(s, 15, false, cMuted);
        tv.setLineSpacing(0, 1.5f);
        tv.setPadding(0, 0, 0, dp(18));
        return tv;
    }

    private View cardText(CharSequence body) {
        TextView tv = text("", 16, false, cInk);
        tv.setText(body);
        tv.setLineSpacing(0, 1.6f);
        tv.setPadding(dp(20), dp(18), dp(20), dp(18));
        tv.setBackground(roundRect(cSurface, cBorder, 1, 20));
        if (!dark) tv.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(14));
        tv.setLayoutParams(lp);
        return tv;
    }

    private Button actionButton(String label, View.OnClickListener listener) {
        Button b = primaryButton(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        lp.setMargins(0, dp(6), 0, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    private Button primaryButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackground(roundRect(cAccent, 0, 0, 999));
        if (!dark) b.setElevation(dp(2));
        return b;
    }

    private Button ghostButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setTextColor(cInk);
        b.setAllCaps(false);
        b.setBackground(roundRect(cSurface, cBorder, 1, 999));
        return b;
    }

    private GradientDrawable roundRect(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radiusDp >= 999 ? dp(999) : dp(radiusDp));
        g.setColor(fill);
        if (strokeDp > 0) g.setStroke(dp(strokeDp), stroke);
        return g;
    }

    private TextView text(String s, int sp, boolean bold, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    /** **marked** and 「quoted」 tap targets: bold accent on soft tint. */
    private CharSequence rich(String raw) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        int i = 0;
        while (i < raw.length()) {
            int open = raw.indexOf("**", i);
            if (open < 0) { appendHighlighted(out, raw.substring(i)); break; }
            appendHighlighted(out, raw.substring(i, open));
            int close = raw.indexOf("**", open + 2);
            if (close < 0) { appendHighlighted(out, raw.substring(open + 2)); break; }
            appendKey(out, raw.substring(open + 2, close));
            i = close + 2;
        }
        return out;
    }

    private void appendHighlighted(SpannableStringBuilder out, String segment) {
        int i = 0;
        while (i < segment.length()) {
            int open = segment.indexOf('「', i);
            int close = open < 0 ? -1 : segment.indexOf('」', open);
            if (open < 0 || close < 0) { out.append(segment.substring(i)); return; }
            out.append(segment.substring(i, open));
            appendKey(out, segment.substring(open, close + 1));
            i = close + 1;
        }
    }

    private void appendKey(SpannableStringBuilder out, String key) {
        int start = out.length();
        out.append(key);
        int end = out.length();
        out.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new ForegroundColorSpan(cAccent), start, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new BackgroundColorSpan(cAccentSoft), start, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    // --------------------------------------------------------------- helpers

    private boolean tryComponents(String[] candidates) {
        for (String candidate : candidates) {
            String[] parts = candidate.split("/", 2);
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(parts[0], parts[1]));
            if (tryStart(intent)) return true;
        }
        return false;
    }

    private boolean tryStart(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private String deviceLine() {
        return Build.MANUFACTURER + " " + Build.MODEL
                + " · Android " + Build.VERSION.RELEASE;
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
