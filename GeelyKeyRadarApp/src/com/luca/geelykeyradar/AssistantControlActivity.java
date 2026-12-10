package com.luca.geelykeyradar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 小V / 快捷方式 / 自动化工具的统一车控确认页。
 *
 * 任何入口都只预选命令，不直接执行：上锁与状态在通过安全策略后可一键执行，
 * 解锁必须再经过一次系统确认对话框。页面不接收外部传入的“已确认”标记。
 */
public class AssistantControlActivity extends Activity {
    public static final String ACTION_STATUS = "com.luca.geelykeyradar.action.ASSISTANT_STATUS";
    public static final String ACTION_LOCK = "com.luca.geelykeyradar.action.ASSISTANT_LOCK";
    public static final String ACTION_UNLOCK = "com.luca.geelykeyradar.action.ASSISTANT_UNLOCK";
    public static final String EXTRA_COMMAND = "command";

    private static final int COLOR_BG = Color.rgb(8, 13, 18);
    private static final int COLOR_CARD = Color.rgb(17, 24, 32);
    private static final int COLOR_TEXT = Color.rgb(232, 238, 245);
    private static final int COLOR_MUTED = Color.rgb(156, 171, 186);
    private static final int COLOR_ACCENT = Color.rgb(102, 211, 250);
    private static final int COLOR_GREEN = Color.rgb(101, 214, 163);
    private static final int COLOR_AMBER = Color.rgb(247, 198, 91);
    private static final int COLOR_RED = Color.rgb(255, 154, 168);

    private AssistantCommandPolicy.Command command = AssistantCommandPolicy.Command.STATUS;
    private TextView statusView;
    private TextView decisionView;
    private TextView resultView;
    private TextView primaryButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTheme(android.R.style.Theme_Material_NoActionBar);
        configureWindow();
        command = commandFromIntent(getIntent());
        setContentView(buildContent());
        render();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        command = commandFromIntent(intent);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(COLOR_BG);
        window.setNavigationBarColor(COLOR_BG);
        window.getDecorView().setSystemUiVisibility(0);
    }

    private static AssistantCommandPolicy.Command commandFromIntent(Intent intent) {
        if (intent == null) return AssistantCommandPolicy.Command.STATUS;
        String action = intent.getAction();
        if (ACTION_UNLOCK.equals(action)) return AssistantCommandPolicy.Command.UNLOCK;
        if (ACTION_LOCK.equals(action)) return AssistantCommandPolicy.Command.LOCK;
        if (ACTION_STATUS.equals(action)) return AssistantCommandPolicy.Command.STATUS;
        return AssistantCommandPolicy.parse(intent.getStringExtra(EXTRA_COMMAND));
    }

    private View buildContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(24));
        scroll.addView(root);

        TextView kicker = text("语音 / 快捷方式入口", 12, COLOR_ACCENT, Typeface.BOLD);
        root.addView(kicker);
        TextView title = text("车辆控制确认", 26, COLOR_TEXT, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = wrap();
        titleLp.topMargin = dp(6);
        root.addView(title, titleLp);
        TextView hint = text("入口只预选操作；是否执行由本页的安全检查与确认按钮决定。",
                13, COLOR_MUTED, Typeface.NORMAL);
        hint.setLineSpacing(dp(3), 1.1f);
        root.addView(hint, top(dp(6)));

        LinearLayout statusCard = card();
        statusCard.addView(text("当前车辆状态", 15, COLOR_TEXT, Typeface.BOLD));
        statusView = text("", 13, COLOR_TEXT, Typeface.NORMAL);
        statusView.setLineSpacing(dp(3), 1.1f);
        statusCard.addView(statusView, top(dp(8)));
        root.addView(statusCard, top(dp(16)));

        LinearLayout decisionCard = card();
        decisionCard.addView(text("本次操作", 15, COLOR_TEXT, Typeface.BOLD));
        decisionView = text("", 13, COLOR_TEXT, Typeface.NORMAL);
        decisionView.setLineSpacing(dp(3), 1.1f);
        decisionCard.addView(decisionView, top(dp(8)));
        primaryButton = text("", 15, Color.rgb(3, 22, 30), Typeface.BOLD);
        primaryButton.setGravity(Gravity.CENTER);
        primaryButton.setPadding(dp(16), dp(14), dp(16), dp(14));
        primaryButton.setBackground(rounded(COLOR_ACCENT, 14));
        primaryButton.setOnClickListener(v -> onPrimary());
        decisionCard.addView(primaryButton, top(dp(12)));
        resultView = text("", 12, COLOR_MUTED, Typeface.NORMAL);
        resultView.setLineSpacing(dp(2), 1.08f);
        decisionCard.addView(resultView, top(dp(10)));
        root.addView(decisionCard, top(dp(12)));

        TextView settings = text("打开完整设置", 15, COLOR_TEXT, Typeface.BOLD);
        settings.setGravity(Gravity.CENTER);
        settings.setPadding(dp(16), dp(14), dp(16), dp(14));
        settings.setBackground(rounded(COLOR_CARD, 14));
        settings.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)));
        root.addView(settings, top(dp(12)));

        TextView close = text("关闭", 15, COLOR_MUTED, Typeface.NORMAL);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(16), dp(14), dp(16), dp(14));
        close.setBackground(rounded(COLOR_CARD, 14));
        close.setOnClickListener(v -> finish());
        root.addView(close, top(dp(8)));
        return scroll;
    }

    private void render() {
        PassiveKeyService service = PassiveKeyService.current();
        PassiveKeyService.Status status = service == null ? null : service.getStatus();
        VehicleIdentity identity = status == null
                ? new VehicleIdentityStore(this).load() : null;

        AssistantCommandPolicy.State state =
                AssistantCommandSupport.state(service, status, this);

        AssistantCommandPolicy.Decision decision =
                AssistantCommandPolicy.decide(command, state);

        String vehicleName = status != null && !status.vehicleName.isEmpty()
                ? status.vehicleName
                : (identity == null ? "未选择车辆" : identity.displayName());
        StringBuilder statusText = new StringBuilder();
        statusText.append("车辆：").append(vehicleName).append('\n');
        statusText.append("状态：").append(status == null ? "无感服务未运行" : status.zone).append('\n');
        statusText.append("信号：").append(state.rssi == Integer.MIN_VALUE
                ? "--" : state.rssi + " dBm");
        if (state.sampleAgeMs >= 0L) {
            statusText.append(" · ").append(String.format(java.util.Locale.ROOT,
                    "%.1f 秒前", state.sampleAgeMs / 1000.0));
        }
        statusText.append('\n').append("官方钥匙：").append(state.officialConnected ? "已连接" : "未连接");
        statusText.append('\n').append("后台：").append(state.serviceRunning ? "服务运行中" : "服务未运行");
        statusView.setText(statusText.toString());

        int color = decision == AssistantCommandPolicy.Decision.ALLOW ? COLOR_GREEN
                : decision == AssistantCommandPolicy.Decision.CONFIRM ? COLOR_AMBER : COLOR_RED;
        decisionView.setText(AssistantCommandPolicy.actionLabel(command)
                + "\n" + AssistantCommandPolicy.reason(command, state));
        decisionView.setTextColor(color);
        primaryButton.setText(command == AssistantCommandPolicy.Command.STATUS
                ? "刷新状态"
                : (command == AssistantCommandPolicy.Command.UNLOCK
                ? "继续解锁并确认" : "执行上锁"));
        primaryButton.setEnabled(decision != AssistantCommandPolicy.Decision.DENY);
        primaryButton.setAlpha(decision == AssistantCommandPolicy.Decision.DENY ? 0.45f : 1f);
    }

    private void onPrimary() {
        if (command == AssistantCommandPolicy.Command.STATUS) {
            render();
            return;
        }
        PassiveKeyService service = PassiveKeyService.current();
        if (service == null) {
            Toast.makeText(this, "无感服务未运行，请先打开吉利无感钥匙", Toast.LENGTH_LONG).show();
            return;
        }
        if (command == AssistantCommandPolicy.Command.UNLOCK) {
            new AlertDialog.Builder(this)
                    .setTitle("确认解锁车辆？")
                    .setMessage("仅在车辆旁使用。确认后本应用会通过官方 App 发送一次解锁指令，"
                            + "不会自动重发；若结果不确定，请直接观察车辆。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认解锁", (dialog, which) ->
                            execute(service, PassiveKeyLogic.Action.UNLOCK))
                    .show();
            return;
        }
        execute(service, PassiveKeyLogic.Action.LOCK);
    }

    private void execute(PassiveKeyService service, PassiveKeyLogic.Action action) {
        String result = service.requestManualControl(action);
        resultView.setText(result);
        Toast.makeText(this, result, Toast.LENGTH_LONG).show();
        render();
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));
        layout.setBackground(rounded(COLOR_CARD, 18));
        return layout;
    }

    private TextView text(String value, int sizeSp, int color, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, style);
        return view;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams top(int marginDp) {
        LinearLayout.LayoutParams lp = wrap();
        lp.topMargin = dp(marginDp);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
