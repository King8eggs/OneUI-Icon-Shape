package io.github.king8eggs.oneuiiconshape;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.ListView;
import android.widget.ArrayAdapter;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * Module settings UI. Values are written to libxposed remote preferences,
 * which the hook reads inside the One UI Home process. If the LSPosed
 * service is not connected yet, values are kept locally and synced when
 * the service binds.
 */
public final class MainActivity extends Activity {

    private XposedService service;
    private SharedPreferences remotePrefs;
    private SharedPreferences localPrefs;
    private TextView statusView;
    private TextView resultView;
    private String pendingCustomPkg;
    private ImageView previewView;
    private Switch enabledSwitch;
    private Switch autofitSwitch;
    private Switch verboseSwitch;
    private Switch bgfillSwitch;
    private RadioGroup shapeGroup;
    private boolean materialYou = true;
    private final java.util.List<RadioButton> shapeButtons =
            new java.util.ArrayList<>();
    private final SeekBar[] customSliders = new SeekBar[5];
    private final SeekBar[] adjustSliders = new SeekBar[4];
    private final TextView[] adjustLabels = new TextView[4];
    private final TextView[] customLabels = new TextView[5];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        localPrefs = getSharedPreferences("local_settings", MODE_PRIVATE);
        materialYou = localPrefs.getBoolean("ui_material_you", true);
        setContentView(buildUi());
        loadIntoUi(localPrefs);
        updatePreview();

        App.setUiListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService boundService) {
                service = boundService;
                try {
                    remotePrefs = service.getRemotePreferences(Settings.GROUP);
                } catch (Throwable t) {
                    remotePrefs = null;
                }
                runOnUiThread(() -> {
                    if (remotePrefs != null) {
                        // Remote prefs are authoritative once available;
                        // seed them from local values on first bind.
                        if (remotePrefs.getAll().isEmpty()) {
                            saveAll(remotePrefs);
                        } else {
                            loadIntoUi(remotePrefs);
                        }
                    }
                    updateStatus();
                    updatePreview();
                });
            }

            @Override
            public void onServiceDied(XposedService deadService) {
                service = null;
                remotePrefs = null;
                runOnUiThread(MainActivity.this::updateStatus);
            }
        });
        updateStatus();
    }

    // ---- Material You minimal styling (dynamic color, no extra deps) ----

    private boolean night() {
        return (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private int sysColor(int lightRes, int darkRes) {
        return getColor(night() ? darkRes : lightRes);
    }

    private int colBg() {
        if (!materialYou) return night() ? Color.rgb(0x12,0x12,0x12) : Color.WHITE;
        return sysColor(android.R.color.system_neutral1_50,
                android.R.color.system_neutral1_900);
    }

    private int colCard() {
        if (!materialYou) return colBg();
        return sysColor(android.R.color.system_neutral2_50,
                android.R.color.system_neutral1_800);
    }

    private int colPrimary() {
        if (!materialYou) return Color.rgb(0x3D, 0x5A, 0xFE);
        return sysColor(android.R.color.system_accent1_600,
                android.R.color.system_accent1_200);
    }

    private int colOnPrimary() {
        return sysColor(android.R.color.system_accent1_0,
                android.R.color.system_accent1_800);
    }

    private int colContainer() {
        if (!materialYou) return night() ? Color.rgb(0x2A,0x2A,0x2A)
                : Color.rgb(0xE8,0xE8,0xE8);
        return sysColor(android.R.color.system_accent1_100,
                android.R.color.system_accent1_700);
    }

    private int colOnContainer() {
        if (!materialYou) return colText();
        return sysColor(android.R.color.system_accent1_900,
                android.R.color.system_accent1_100);
    }

    private int colText() {
        if (!materialYou) return night() ? Color.WHITE : Color.BLACK;
        return sysColor(android.R.color.system_neutral1_900,
                android.R.color.system_neutral1_50);
    }

    private int colSub() {
        if (!materialYou) return night() ? Color.rgb(0xBB,0xBB,0xBB)
                : Color.rgb(0x55,0x55,0x55);
        return sysColor(android.R.color.system_neutral2_700,
                android.R.color.system_neutral2_200);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(colCard(), materialYou ? 24 : 4));
        card.setPadding(dp(20), dp(16), dp(20), dp(16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(16);
        card.setLayoutParams(params);
        if (title != null) {
            TextView t = new TextView(this);
            t.setText(title);
            t.setTextSize(15);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(colPrimary());
            t.setPadding(0, 0, 0, dp(8));
            card.addView(t);
        }
        parent.addView(card);
        return card;
    }

    private void styleButton(Button b, boolean primary) {
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(rounded(primary ? colPrimary() : colContainer(),
                materialYou ? 999 : 4));
        b.setTextColor(primary ? colOnPrimary() : colOnContainer());
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        b.setLayoutParams(params);
    }

    private Button addButton(LinearLayout parent, String text,
            boolean primary, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        styleButton(b, primary);
        b.setOnClickListener(listener);
        parent.addView(b);
        return b;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (statusView != null) updateStatus();
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(colBg());
        root.setPadding(dp(20), dp(28), dp(20), dp(32));

        TextView title = new TextView(this);
        title.setText("OneUI Icon Shape");
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(colText());
        root.addView(title);

        statusView = new TextView(this);
        statusView.setTextSize(13);
        statusView.setTextColor(colSub());
        statusView.setPadding(0, dp(6), 0, 0);
        root.addView(statusView);

        // Shape card: preview + chip grid
        LinearLayout shapeCard = card(root, "Icon shape");
        previewView = new ImageView(this);
        LinearLayout.LayoutParams previewParams =
                new LinearLayout.LayoutParams(dp(112), dp(112));
        previewParams.gravity = Gravity.CENTER_HORIZONTAL;
        previewParams.topMargin = dp(4);
        previewParams.bottomMargin = dp(16);
        previewView.setLayoutParams(previewParams);
        shapeCard.addView(previewView);

        String[][] shapes = {
                {"Diagonal", Settings.SHAPE_DIAGONAL},
                {"Circle", Settings.SHAPE_CIRCLE},
                {"Rounded", Settings.SHAPE_ROUNDED},
                {"Square", Settings.SHAPE_SQUARE},
                {"Squircle", Settings.SHAPE_SQUIRCLE},
                {"Hexagon", Settings.SHAPE_HEXAGON},
                {"Octagon", Settings.SHAPE_OCTAGON},
                {"Diamond", Settings.SHAPE_DIAMOND},
                {"Pentagon", Settings.SHAPE_PENTAGON},
                {"Teardrop", Settings.SHAPE_TEARDROP},
                {"Leaf", Settings.SHAPE_LEAF},
                {"Arch", Settings.SHAPE_ARCH},
                {"Shield", Settings.SHAPE_SHIELD},
                {"Heart", Settings.SHAPE_HEART},
                {"Star", Settings.SHAPE_STAR},
        };
        shapeGroup = new RadioGroup(this);
        for (int row = 0; row < shapes.length; row += 3) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3 && row + col < shapes.length; col++) {
                String[] shape = shapes[row + col];
                RadioButton chip = new RadioButton(this);
                chip.setText(shape[0]);
                chip.setTag(shape[1]);
                chip.setButtonDrawable(null);
                chip.setGravity(Gravity.CENTER);
                chip.setTextSize(14);
                chip.setPadding(dp(4), dp(10), dp(4), dp(10));
                StateListDrawable bg = new StateListDrawable();
                bg.addState(new int[]{android.R.attr.state_checked},
                        rounded(colContainer(), 999));
                bg.addState(new int[]{}, rounded(colBg(), 999));
                chip.setBackground(bg);
                chip.setTextColor(new ColorStateList(
                        new int[][]{{android.R.attr.state_checked}, {}},
                        new int[]{colOnContainer(), colSub()}));
                chip.setOnClickListener(v -> {
                    for (RadioButton other : shapeButtons) {
                        other.setChecked(other == chip);
                    }
                    loadAdjustForShape(selectedShape());
                    persist();
                    updatePreview();
                });
                LinearLayout.LayoutParams chipParams =
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                chipParams.setMargins(dp(3), dp(3), dp(3), dp(3));
                chip.setLayoutParams(chipParams);
                shapeButtons.add(chip);
                rowLayout.addView(chip);
            }
            shapeCard.addView(rowLayout);
        }

        // Adjust card
        LinearLayout adjustCard = card(root, "Adjust");
        String[] adjNames = {"Scale %", "Rotation deg", "Corner smoothing",
                "Diagonal cut overlay"};
        int[] adjDefaults = {100, 45, 0, 0};
        int[] adjMax = {120, 90, 30, 50};
        for (int i = 0; i < 4; i++) {
            TextView label = new TextView(this);
            label.setTextSize(14);
            label.setTextColor(colText());
            label.setPadding(0, dp(10), 0, 0);
            adjustLabels[i] = label;
            adjustCard.addView(label);
            SeekBar bar = new SeekBar(this);
            bar.setMax(adjMax[i]);
            if (i == 0) bar.setMin(50);
            bar.setProgress(adjDefaults[i]);
            bar.setProgressTintList(ColorStateList.valueOf(colPrimary()));
            bar.setThumbTintList(ColorStateList.valueOf(colPrimary()));
            final int idx = i;
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                    int shown = idx == 1 ? v - 45 : v;
                    adjustLabels[idx].setText(adjNames[idx] + ": " + shown);
                    if (user) {
                        saveAdjustForShape(selectedShape());
                        updatePreview();
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar b) { }
                @Override public void onStopTrackingTouch(SeekBar b) { }
            });
            adjustSliders[i] = bar;
            adjustCard.addView(bar);
            int shown0 = i == 1 ? 0 : adjDefaults[i];
            label.setText(adjNames[i] + ": " + shown0);
        }
        addButton(adjustCard, "Reset adjustments", false, v -> {
            adjustSliders[0].setProgress(100);
            adjustSliders[1].setProgress(45);
            adjustSliders[2].setProgress(0);
            adjustSliders[3].setProgress(0);
            saveAdjustForShape(selectedShape());
            updatePreview();
            Toast.makeText(this, "Adjustments reset. Tap Save settings to apply.",
                    Toast.LENGTH_LONG).show();
        });

        // Options card
        LinearLayout optionsCard = card(root, "Options");
        enabledSwitch = addSwitch(optionsCard, "Master switch", true);
        autofitSwitch = addSwitch(optionsCard, "Auto-fit", true);
        bgfillSwitch = addSwitch(optionsCard, "Background fill", false);
        verboseSwitch = addSwitch(optionsCard, "Diagnostic log", false);

        addButton(root, "Save settings", true, v -> applySettings());

        // Custom icons card
        LinearLayout customCard = card(root, "Custom icons");
        addButton(customCard, "Custom app icon", false,
                v -> showAppPicker());
        addButton(customCard, "Restore default icon", false,
                v -> showRestorePicker());

        // Tools card
        LinearLayout toolsCard = card(root, "Icon DB tools (root)");
        addButton(toolsCard, "Clear icon DB + restart", false,
                v -> clearIconDb());
        addButton(toolsCard, "Force restart One UI Home", false,
                v -> restartLauncher());
        addButton(toolsCard, "Rewrite DB icons to diagonal", false,
                v -> rewriteIconDb());
        addButton(toolsCard, "Restore DB icons", false,
                v -> restoreIconDb());

        // Log card
        LinearLayout logCard = card(root, "Log");
        resultView = new TextView(this);
        resultView.setTextSize(13);
        resultView.setTextColor(colSub());
        logCard.addView(resultView);
        addButton(logCard, "View log", false, v -> showLog());
        addButton(logCard, "Copy log", false, v -> copyResult("log"));
        addButton(logCard, "Copy result", false, v -> copyResult("result"));

        TextView help = new TextView(this);
        help.setText("Settings are stored locally and synced to the hook "
                + "via LSPosed. No overlay is used, so a soft reboot or "
                + "reboot does not reset the shape.");
        help.setTextSize(12);
        help.setTextColor(colSub());
        help.setPadding(dp(4), dp(20), dp(4), 0);
        root.addView(help);

        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams themeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        themeParams.topMargin = dp(16);
        themeRow.setLayoutParams(themeParams);
        String[] themeNames = {"Default", "Material You"};
        for (int i = 0; i < 2; i++) {
            final boolean material = i == 1;
            Button themeButton = new Button(this);
            themeButton.setText(themeNames[i]);
            boolean selected = materialYou == material;
            styleButton(themeButton, selected);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            bp.setMargins(dp(3), 0, dp(3), 0);
            themeButton.setLayoutParams(bp);
            themeButton.setOnClickListener(v -> {
                if (materialYou != material) {
                    localPrefs.edit().putBoolean("ui_material_you", material)
                            .commit();
                    recreate();
                }
            });
            themeRow.addView(themeButton);
        }
        root.addView(themeRow);


        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(colBg());
        scroll.addView(root);
        return scroll;
    }

    private void copyResult(String label) {
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                "OneUIIconShape " + label, resultView.getText()));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    private void applySettings() {
        persist();
        new Thread(() -> {
            try {
                String dir = "/data_mirror/data_ce/null/0/"
                        + "com.sec.android.app.launcher/databases";
                String cmd = "touch /data/local/tmp/oneui_icon_shape_custom_shape; "
                        + "echo " + adjustParams()
                        + " > /data/local/tmp/oneui_icon_shape_adjust; "
                        + "chmod 644 /data/local/tmp/oneui_icon_shape_adjust; "
                        + "echo " + selectedShape()
                        + " > /data/local/tmp/oneui_icon_shape_shape; "
                        + "chmod 644 /data/local/tmp/oneui_icon_shape_shape; "
                        + (enabledSwitch.isChecked()
                                ? "rm -f /data/local/tmp/oneui_icon_shape_disabled; "
                                : "touch /data/local/tmp/oneui_icon_shape_disabled; ")
                        + "am force-stop com.android.settings; "
                        + "am force-stop com.sec.android.app.launcher; "
                        + "rm -f " + dir + "/Icon.db " + dir + "/Icon.db-wal "
                        + dir + "/Icon.db-shm " + dir + "/FolderIcon.db "
                        + dir + "/FolderIcon.db-wal " + dir + "/FolderIcon.db-shm; "
                        + "echo APPLIED";
                String out = runSu(cmd);
                runOnUiThread(() -> resultView.setText("Shape applied: "
                        + selectedShape() + "\n" + out));
            } catch (Throwable t) {
                runOnUiThread(() -> resultView.setText("Apply failed: " + t));
            }
        }).start();
    }

    private Switch addSwitch(LinearLayout parent, String label, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setTextColor(colText());
        sw.setPadding(0, dp(10), 0, dp(10));
        sw.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{colOnPrimary(), colSub()}));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{colPrimary(), colContainer()}));
        sw.setChecked(def);
        sw.setOnCheckedChangeListener((button, isChecked) -> persist());
        parent.addView(sw);
        return sw;
    }

    private void addShapeOption(RadioGroup group, String label, String value) {
        RadioButton rb = new RadioButton(this);
        rb.setText(label);
        rb.setTag(value);
        group.addView(rb);
    }

    private void loadIntoUi(SharedPreferences prefs) {
        enabledSwitch.setChecked(prefs.getBoolean(Settings.KEY_ENABLED, true));
        autofitSwitch.setChecked(prefs.getBoolean(Settings.KEY_AUTOFIT, true));
        verboseSwitch.setChecked(prefs.getBoolean(Settings.KEY_VERBOSE, false));
        bgfillSwitch.setChecked(prefs.getBoolean(Settings.KEY_BGFILL, false));
        String shape = prefs.getString(Settings.KEY_SHAPE, Settings.SHAPE_DIAGONAL);
        for (RadioButton rb : shapeButtons) {
            rb.setChecked(shape.equals(rb.getTag()));
        }
    }

    private void saveAdjustForShape(String shape) {
        if (localPrefs != null) {
            localPrefs.edit().putString("adj_" + shape, adjustParams()).commit();
        }
    }

    private void loadAdjustForShape(String shape) {
        if (localPrefs == null || adjustSliders[0] == null) return;
        String saved = localPrefs.getString("adj_" + shape, "100,0,0,0");
        try {
            String[] parts = saved.split(",");
            adjustSliders[0].setProgress(Integer.parseInt(parts[0]));
            adjustSliders[1].setProgress(Integer.parseInt(parts[1]) + 45);
            adjustSliders[2].setProgress(Integer.parseInt(parts[2]));
            adjustSliders[3].setProgress(Integer.parseInt(parts[3]));
        } catch (Throwable ignored) {
        }
    }

    private float[] adjustValues() {
        return new float[]{adjustSliders[0].getProgress(),
                adjustSliders[1].getProgress() - 45,
                adjustSliders[2].getProgress(),
                adjustSliders[3].getProgress()};
    }

    private String adjustParams() {
        float[] v = adjustValues();
        return (int) v[0] + "," + (int) v[1] + "," + (int) v[2] + "," + (int) v[3];
    }

    private void showAppPicker() {
        showAppPicker(false, null);
    }

    private void showRestorePicker() {
        new Thread(() -> {
            java.util.Set<String> customPkgs = new java.util.HashSet<>();
            try {
                Process process = Runtime.getRuntime().exec(new String[]{
                        "su", "-c", "ls /data/local/tmp/oneui_icons 2>/dev/null"});
                String output = new String(process.getInputStream()
                        .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                process.waitFor();
                for (String line : output.split("\n")) {
                    line = line.trim();
                    if (line.endsWith(".png")) {
                        customPkgs.add(line.substring(0, line.length() - 4));
                    }
                }
            } catch (Throwable ignored) {
            }
            runOnUiThread(() -> showAppPicker(true, customPkgs));
        }).start();
    }

    private void restoreDefaultIcon(String pkg) {
        new Thread(() -> {
            try {
                String dir = "/data_mirror/data_ce/null/0/"
                        + "com.sec.android.app.launcher/databases";
                // Remove only this app's custom icon; shape settings and
                // other custom icons stay untouched, so the restored
                // default icon still gets the selected shape.
                String cmd = "rm -f /data/local/tmp/oneui_icons/" + pkg
                        + ".png; "
                        + "am force-stop com.android.settings; "
                        + "am force-stop com.sec.android.app.launcher; "
                        + "rm -f " + dir + "/Icon.db " + dir + "/Icon.db-wal "
                        + dir + "/Icon.db-shm; echo DONE";
                Process process = Runtime.getRuntime().exec(
                        new String[]{"su", "-c", cmd});
                String output = new String(process.getInputStream()
                        .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                process.waitFor();
                runOnUiThread(() -> resultView.setText(
                        "Default icon restored (shape kept): " + pkg
                        + "\n" + output));
            } catch (Throwable t) {
                runOnUiThread(() -> resultView.setText(
                        "Restore default icon failed: " + t));
            }
        }).start();
    }

    private void showAppPicker(boolean restore,
            java.util.Set<String> customPkgs) {
        java.util.List<android.content.pm.ApplicationInfo> apps =
                new java.util.ArrayList<>(getPackageManager()
                        .getInstalledApplications(0));
        java.util.Collections.sort(apps, (a, b) -> String.valueOf(
                getPackageManager().getApplicationLabel(a)).compareToIgnoreCase(
                String.valueOf(getPackageManager().getApplicationLabel(b))));
        java.util.List<android.content.pm.ApplicationInfo> filtered =
                new java.util.ArrayList<>(apps);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(8), dp(16), dp(8));
        android.widget.EditText search = new android.widget.EditText(this);
        search.setHint("Search app or package");
        layout.addView(search);
        ListView list = new ListView(this);
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(480)));

        ArrayAdapter<android.content.pm.ApplicationInfo> adapter =
                new ArrayAdapter<android.content.pm.ApplicationInfo>(
                        this, 0, filtered) {
                    @Override
                    public android.view.View getView(int position,
                            android.view.View convertView,
                            android.view.ViewGroup parent) {
                        LinearLayout row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setPadding(dp(8), dp(8), dp(8), dp(8));
                        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        android.content.pm.ApplicationInfo info = getItem(position);
                        ImageView icon = new ImageView(MainActivity.this);
                        icon.setImageDrawable(getPackageManager()
                                .getApplicationIcon(info));
                        row.addView(icon, new LinearLayout.LayoutParams(
                                dp(44), dp(44)));
                        TextView text = new TextView(MainActivity.this);
                        boolean system = (info.flags
                                & android.content.pm.ApplicationInfo
                                        .FLAG_SYSTEM) != 0;
                        text.setText(getPackageManager()
                                .getApplicationLabel(info)
                                + (system ? "  [system]" : "")
                                + (customPkgs != null && customPkgs
                                        .contains(info.packageName)
                                        ? "  [custom]" : "")
                                + "\n" + info.packageName);
                        text.setPadding(dp(12), 0, 0, 0);
                        row.addView(text);
                        return row;
                    }
                };
        list.setAdapter(adapter);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a,
                    int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a,
                    int b, int c) {
                String q = s.toString().toLowerCase();
                filtered.clear();
                for (android.content.pm.ApplicationInfo info : apps) {
                    String label = String.valueOf(getPackageManager()
                            .getApplicationLabel(info)).toLowerCase();
                    if (label.contains(q)
                            || info.packageName.toLowerCase().contains(q)) {
                        filtered.add(info);
                    }
                }
                adapter.notifyDataSetChanged();
            }
            @Override public void afterTextChanged(
                    android.text.Editable s) { }
        });

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle(restore ? "Restore default icon"
                        : "Custom app icon")
                .setView(layout)
                .setNegativeButton("Cancel", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            android.content.pm.ApplicationInfo info = filtered.get(position);
            dialog.dismiss();
            if (restore) {
                restoreDefaultIcon(info.packageName);
                return;
            }
            boolean integrityCritical = info.packageName.equals(
                    "com.google.android.gms")
                    || info.packageName.equals("com.android.vending")
                    || info.packageName.equals("com.google.android.gsf")
                    || info.packageName.startsWith("com.google.android.gms.");
            if (integrityCritical) {
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Play Integrity warning")
                        .setMessage("This app (Google Play services / Play "
                                + "Store) is part of Play Integrity checks. "
                                + "Changing only its displayed icon does not "
                                + "modify its APK or signature, but do not "
                                + "modify, replace or disable this app itself "
                                + "or Play Integrity will fail. "
                                + "Not recommended. Continue?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Continue", (d, w) ->
                                pickCustomIcon(info.packageName))
                        .show();
            } else {
                pickCustomIcon(info.packageName);
            }
        });
        dialog.show();
    }

    private void pickCustomIcon(String pkg) {
        pendingCustomPkg = pkg;
        android.content.Intent intent = new android.content.Intent(
                android.content.Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(intent, 1001);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 1001 || resultCode != RESULT_OK || data == null
                || data.getData() == null || pendingCustomPkg == null) {
            return;
        }
        String pkg = pendingCustomPkg;
        new Thread(() -> {
            try {
                java.io.InputStream in = getContentResolver()
                        .openInputStream(data.getData());
                android.graphics.Bitmap bmp =
                        android.graphics.BitmapFactory.decodeStream(in);
                in.close();
                if (bmp == null) throw new IllegalStateException("decode failed");
                // Aspect-preserving fit into 512x512, transparent padding.
                android.graphics.Bitmap square = android.graphics.Bitmap
                        .createBitmap(512, 512,
                                android.graphics.Bitmap.Config.ARGB_8888);
                float scale = Math.min(512f / bmp.getWidth(),
                        512f / bmp.getHeight());
                int fitW = Math.max(1, Math.round(bmp.getWidth() * scale));
                int fitH = Math.max(1, Math.round(bmp.getHeight() * scale));
                android.graphics.Bitmap fitted = android.graphics.Bitmap
                        .createScaledBitmap(bmp, fitW, fitH, true);
                new android.graphics.Canvas(square).drawBitmap(fitted,
                        (512 - fitW) / 2f, (512 - fitH) / 2f, null);
                java.io.File outFile = new java.io.File(
                        getExternalFilesDir(null), pkg + ".png");
                java.io.FileOutputStream out = new java.io.FileOutputStream(outFile);
                square.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                String dir = "/data_mirror/data_ce/null/0/"
                        + "com.sec.android.app.launcher/databases";
                String cmd = "rm -f /data/local/tmp/oneui_icon_shape_custom_shape; "
                        + "mkdir -p /data/local/tmp/oneui_icons; "
                        + "cp " + outFile.getAbsolutePath()
                        + " /data/local/tmp/oneui_icons/" + pkg + ".png; "
                        + "chmod 644 /data/local/tmp/oneui_icons/" + pkg + ".png; "
                        + "am force-stop com.sec.android.app.launcher; "
                        + "rm -f " + dir + "/Icon.db " + dir + "/Icon.db-wal "
                        + dir + "/Icon.db-shm; echo DONE";
                Process process = Runtime.getRuntime().exec(
                        new String[]{"su", "-c", cmd});
                String output = new String(process.getInputStream()
                        .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                process.waitFor();
                runOnUiThread(() -> resultView.setText(
                        "Custom icon applied: " + pkg + "\n" + output));
            } catch (Throwable t) {
                runOnUiThread(() -> resultView.setText(
                        "Custom icon failed: " + t));
            }
        }).start();
    }

    private String selectedShape() {
        for (RadioButton rb : shapeButtons) {
            if (rb.isChecked()) {
                return (String) rb.getTag();
            }
        }
        return Settings.SHAPE_DIAGONAL;
    }

    private void saveAll(SharedPreferences prefs) {
        prefs.edit()
                .putBoolean(Settings.KEY_ENABLED, enabledSwitch.isChecked())
                .putBoolean(Settings.KEY_AUTOFIT, autofitSwitch.isChecked())
                .putBoolean(Settings.KEY_VERBOSE, verboseSwitch.isChecked())
                .putBoolean(Settings.KEY_BGFILL, bgfillSwitch.isChecked())
                .putString(Settings.KEY_SHAPE, selectedShape())
                .commit();
    }

    private void persist() {
        saveAll(localPrefs);
        if (remotePrefs != null) {
            saveAll(remotePrefs);
        }
    }

    private void updateStatus() {
        statusView.setText(service != null && remotePrefs != null
                ? "LSPosed connected"
                : "LSPosed not connected");
    }

    /** Sample icon clipped with the selected shape, same DST_IN approach. */
    private void updatePreview() {
        int size = 288;
        Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(src);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(colPrimary());
        canvas.drawRect(0, 0, size, size, bg);
        Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        fg.setColor(colOnPrimary());
        fg.setTextSize(150);
        fg.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("A", size / 2f, size / 2f + 55, fg);

        Bitmap maskBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas maskCanvas = new Canvas(maskBmp);
        Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        maskPaint.setColor(Color.BLACK);
        float smoothing = adjustValues()[2];
        if (smoothing > 0) {
            maskPaint.setPathEffect(new android.graphics.CornerPathEffect(
                    smoothing * size / 100f));
        }
        maskCanvas.drawPath(previewMaskPath(selectedShape(), size), maskPaint);

        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas outCanvas = new Canvas(out);
        outCanvas.drawBitmap(src, 0, 0, null);
        Paint xfer = new Paint(Paint.ANTI_ALIAS_FLAG);
        xfer.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        outCanvas.drawBitmap(maskBmp, 0, 0, xfer);
        previewView.setImageBitmap(out);
    }

    private Path previewMaskPath(String shape, int size) {
        Path base = ShapePaths.forShape(shape);
        if (base == null) {
            base = new Path();
            base.moveTo(10, 0);
            base.lineTo(74, 0);
            base.cubicTo(78, 0, 81, 1.5f, 83.5f, 4);
            base.lineTo(96, 16.5f);
            base.cubicTo(98.5f, 19, 100, 22, 100, 26);
            base.lineTo(100, 90);
            base.cubicTo(100, 95.5f, 95.5f, 100, 90, 100);
            base.lineTo(26, 100);
            base.cubicTo(22, 100, 19, 98.5f, 16.5f, 96);
            base.lineTo(4, 83.5f);
            base.cubicTo(1.5f, 81, 0, 78, 0, 74);
            base.lineTo(0, 10);
            base.cubicTo(0, 4.5f, 4.5f, 0, 10, 0);
            base.close();
        }
        base = ShapePaths.adjust(base, adjustValues());
        Path scaled = new Path();
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(size / 100f, size / 100f);
        base.transform(m, scaled);
        return scaled;
    }

    /**
     * Delete One UI Home icon cache DBs and restart the launcher via su.
     * Force-stop first so the launcher cannot rewrite the DB from its
     * in-memory cache after deletion.
     */
    private volatile String lastDbDiag = "";
    private volatile String dbSourceDir =
            "/data_mirror/data_ce/null/0/com.sec.android.app.launcher/databases";

    private void rewriteIconDb() {
        resultView.setText("改寫 DB 中…");
        new Thread(() -> {
            String result;
            try {
                java.io.File dir = getExternalFilesDir(null);
                String work = dir.getAbsolutePath();
                String pull = "am force-stop com.sec.android.app.launcher; "
                        + "dir=/data_mirror/data_ce/null/0/"
                        + "com.sec.android.app.launcher/databases; "
                        + "echo dir=$dir; ls -l $dir 2>&1; "
                        + "for f in Icon.db Icon.db-wal Icon.db-shm "
                        + "FolderIcon.db FolderIcon.db-wal FolderIcon.db-shm; do "
                        + "cp -v $dir/$f " + work + "/$f 2>&1; "
                        + "chmod 666 " + work + "/$f 2>&1; done; "
                        + "ls -l " + work + " 2>&1; echo PULLED";
                String pullOut = runSu(pull);
                lastDbDiag = "work=" + work + "\n" + pullOut + "\n";
                // Remember source dir for push-back.
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("found=(\\S+)").matcher(pullOut);
                if (m.find()) {
                    String foundPath = m.group(1);
                    dbSourceDir = foundPath.substring(0, foundPath.lastIndexOf('/'));
                }
                int total = 0;
                for (String name : new String[]{"Icon.db", "FolderIcon.db"}) {
                    java.io.File dbFile = new java.io.File(dir, name);
                    if (dbFile.exists() && dbFile.length() > 0) {
                        total += rewriteDbFile(dbFile);
                    }
                }
                String push = "for f in Icon.db Icon.db-wal Icon.db-shm "
                        + "FolderIcon.db FolderIcon.db-wal FolderIcon.db-shm; do "
                        + "if [ -f " + dbSourceDir + "/$f ]; then "
                        + "cp " + dbSourceDir + "/$f " + dbSourceDir
                        + "/$f.bak.tmp || exit 1; "
                        + "mv " + dbSourceDir + "/$f.bak.tmp " + dbSourceDir
                        + "/$f.bak || exit 1; fi; done; "
                        + "for f in Icon.db FolderIcon.db; do "
                        + "dst=" + dbSourceDir + "/$f; "
                        + "if [ -f " + work + "/$f ]; then "
                        + "owner=$(stat -c %u:%g $dst 2>/dev/null); "
                        + "cp " + work + "/$f $dst.tmp || exit 1; "
                        + "mv $dst.tmp $dst || exit 1; "
                        + "rm -f $dst-wal $dst-shm; "
                        + "if [ -n \"$owner\" ]; then chown $owner $dst "
                        + "|| exit 1; fi; "
                        + "chmod 660 $dst || exit 1; "
                        + "restorecon $dst 2>/dev/null; fi; done; echo PUSHED";
                String out = runSu(push);
                result = "DB 改寫完成，共處理 " + total + " 個圖示。" + out
                        + "\n" + lastDbDiag;
            } catch (Throwable t) {
                result = "DB 改寫失敗：" + t;
            }
            String finalResult = result;
            runOnUiThread(() -> {
                resultView.setText(finalResult);
                Toast.makeText(this, finalResult, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private int rewriteDbFile(java.io.File dbFile) {
        int count = 0;
        StringBuilder diag = new StringBuilder();
        android.database.sqlite.SQLiteDatabase db =
                android.database.sqlite.SQLiteDatabase.openDatabase(
                        dbFile.getAbsolutePath(), null,
                        android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
        try {
            java.util.List<String> tables = new java.util.ArrayList<>();
            try (android.database.Cursor c = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table'", null)) {
                while (c.moveToNext()) tables.add(c.getString(0));
            }
            diag.append(dbFile.getName()).append(" tables=").append(tables).append('\n');
            for (String table : tables) {
                if (table.startsWith("sqlite_") || table.equals("android_metadata")
                        || table.equals("room_master_table")) continue;
                java.util.List<String> columns = new java.util.ArrayList<>();
                try (android.database.Cursor c = db.rawQuery(
                        "PRAGMA table_info(\"" + table + "\")", null)) {
                    while (c.moveToNext()) {
                        columns.add(c.getString(1) + ":" + c.getString(2));
                    }
                }
                diag.append(table).append(" columns=").append(columns).append('\n');
                try (android.database.Cursor c = db.rawQuery(
                        "SELECT rowid, * FROM \"" + table + "\"", null)) {
                    String[] names = c.getColumnNames();
                    while (c.moveToNext()) {
                        long rowid = c.getLong(0);
                        for (int i = 1; i < names.length; i++) {
                            if (c.getType(i) != android.database.Cursor.FIELD_TYPE_BLOB) {
                                continue;
                            }
                            byte[] blob = c.getBlob(i);
                            if (blob == null || blob.length < 100) continue;
                            android.graphics.Bitmap bmp =
                                    android.graphics.BitmapFactory.decodeByteArray(
                                            blob, 0, blob.length);
                            if (bmp == null || bmp.getWidth() < 48) continue;
                            android.graphics.Bitmap clipped = clipDiagonal(bmp);
                            java.io.ByteArrayOutputStream baos =
                                    new java.io.ByteArrayOutputStream();
                            clipped.compress(android.graphics.Bitmap.CompressFormat.PNG,
                                    100, baos);
                            android.content.ContentValues values =
                                    new android.content.ContentValues();
                            values.put(names[i], baos.toByteArray());
                            db.update(table, values, "rowid=?",
                                    new String[]{String.valueOf(rowid)});
                            count++;
                        }
                    }
                }
            }
            // Merge WAL into the main file and verify before push-back;
            // a failed check aborts the rewrite (no push).
            try (android.database.Cursor c = db.rawQuery(
                    "PRAGMA wal_checkpoint(TRUNCATE)", null)) {
                if (c.moveToFirst()) {
                    int busy = c.getInt(0);
                    diag.append(dbFile.getName()).append(" checkpoint busy=")
                            .append(busy).append(" log=").append(c.getInt(1))
                            .append(" checkpointed=").append(c.getInt(2))
                            .append('\n');
                    if (busy != 0) {
                        throw new IllegalStateException(
                                "wal_checkpoint busy for " + dbFile.getName());
                    }
                }
            }
            try (android.database.Cursor c = db.rawQuery(
                    "PRAGMA integrity_check", null)) {
                String integrity = c.moveToFirst() ? c.getString(0) : "no result";
                diag.append(dbFile.getName()).append(" integrity_check=")
                        .append(integrity).append('\n');
                if (!"ok".equals(integrity)) {
                    throw new IllegalStateException("integrity_check failed for "
                            + dbFile.getName() + ": " + integrity);
                }
            }
        } finally {
            db.close();
        }
        lastDbDiag += diag.toString();
        return count;
    }

    private android.graphics.Bitmap clipDiagonal(android.graphics.Bitmap src) {
        int size = Math.max(src.getWidth(), src.getHeight());
        android.graphics.Bitmap square = android.graphics.Bitmap.createBitmap(
                size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(square);
        canvas.drawBitmap(src, 0, 0, null);
        android.graphics.Path mask = new android.graphics.Path();
        try {
            Class<?> parser = Class.forName("android.util.PathParser");
            mask = (android.graphics.Path) parser
                    .getMethod("createPathFromPathData", String.class)
                    .invoke(null, "M10,0 L74,0 C78,0 81,1.5 83.5,4 L96,16.5 "
                            + "C98.5,19 100,22 100,26 L100,90 C100,95.5 95.5,100 90,100 "
                            + "L26,100 C22,100 19,98.5 16.5,96 L4,83.5 C1.5,81 0,78 0,74 "
                            + "L0,10 C0,4.5 4.5,0 10,0 Z");
        } catch (Throwable ignored) {
            mask.addRoundRect(new android.graphics.RectF(0, 0, 100, 100),
                    20, 20, android.graphics.Path.Direction.CW);
        }
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setScale(size / 100f, size / 100f);
        android.graphics.Path scaled = new android.graphics.Path();
        mask.transform(matrix, scaled);
        android.graphics.Bitmap maskBitmap = android.graphics.Bitmap.createBitmap(
                size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas maskCanvas = new android.graphics.Canvas(maskBitmap);
        android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        maskCanvas.drawPath(scaled, paint);
        paint.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.DST_IN));
        canvas.drawBitmap(maskBitmap, 0, 0, paint);
        return square;
    }

    private String runSu(String command) throws Exception {
        Process process = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
        StringBuilder out = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) out.append(line).append('\n');
        }
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IllegalStateException(
                    "su exited " + exit + ": " + out.toString().trim());
        }
        return out.toString().trim();
    }

    private void restoreIconDb() {
        // Turn master switch off first, otherwise hooks re-clip on
        // regeneration (Hook6) and display (Hook4).
        enabledSwitch.setChecked(false);
        persist();
        resultView.setText("已關閉總開關，復原 DB 中…");
        new Thread(() -> {
            String result;
            try {
                String dir = "/data_mirror/data_ce/null/0/"
                        + "com.sec.android.app.launcher/databases";
                String script = "touch /data/local/tmp/oneui_icon_shape_disabled; "
                        + "chmod 644 /data/local/tmp/oneui_icon_shape_disabled; "
                        + "am force-stop com.sec.android.app.launcher; "
                        + "for f in Icon.db FolderIcon.db; do "
                        + "if [ -f " + dir + "/$f.bak ]; then "
                        + "owner=$(stat -c %u:%g " + dir + "/$f 2>/dev/null); "
                        + "cp " + dir + "/$f.bak " + dir + "/$f; "
                        + "if [ -f " + dir + "/$f-wal.bak ]; then cp " + dir
                        + "/$f-wal.bak " + dir + "/$f-wal; else rm -f " + dir
                        + "/$f-wal; fi; "
                        + "if [ -f " + dir + "/$f-shm.bak ]; then cp " + dir
                        + "/$f-shm.bak " + dir + "/$f-shm; else rm -f " + dir
                        + "/$f-shm; fi; "
                        + "[ -n \"$owner\" ] && chown $owner " + dir + "/$f; "
                        + "chmod 660 " + dir + "/$f; restorecon " + dir + "/$f 2>/dev/null; "
                        + "echo restored $f; "
                        + "else rm -f " + dir + "/$f " + dir + "/$f-wal " + dir + "/$f-shm; "
                        + "echo deleted $f regenerate; fi; done; echo DONE";
                result = "DB 復原完成。\n" + runSu(script);
            } catch (Throwable t) {
                result = "DB 復原失敗：" + t;
            }
            String finalResult = result;
            runOnUiThread(() -> {
                resultView.setText(finalResult);
                Toast.makeText(this, finalResult, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private void restartLauncher() {
        resultView.setText("重啟 One UI Home 中…");
        new Thread(() -> {
            String result;
            try {
                result = "One UI Home 已強制重啟。\n" + runSu(
                        "am force-stop com.sec.android.app.launcher; "
                        + "am start -a android.intent.action.MAIN "
                        + "-c android.intent.category.HOME; echo DONE");
            } catch (Throwable t) {
                result = "重啟失敗：" + t;
            }
            String finalResult = result;
            runOnUiThread(() -> {
                resultView.setText(finalResult);
                Toast.makeText(this, finalResult, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private void clearIconDb() {
        resultView.setText("執行中…（若跳出 Root 授權提示請允許）");
        new Thread(() -> {
            String output;
            try {
                String command = "am force-stop com.android.settings; "
                        + "am force-stop com.sec.android.app.launcher"
                        + " && rm -f"
                        + " /data_mirror/data_ce/null/0/com.sec.android.app.launcher/databases/Icon.db*"
                        + " /data_mirror/data_ce/null/0/com.sec.android.app.launcher/databases/FolderIcon.db*"
                        + " && echo DONE";
                Process process = Runtime.getRuntime().exec(
                        new String[]{"su", "-c", command});
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getErrorStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                int exit = process.waitFor();
                output = "exit=" + exit + " " + sb.toString().trim()
                        + (exit == 0
                                ? "\n已清除，請回主畫面等待圖示重新產生。"
                                : "\n失敗：請確認已授予本 app Root 權限。");
            } catch (Throwable t) {
                output = "執行失敗：" + t.getMessage()
                        + "\n請確認裝置已 Root 且允許本 app 使用 su。";
            }
            String result = output;
            runOnUiThread(() -> {
                resultView.setText(result);
                Toast.makeText(this, result, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private void showLog() {
        resultView.setText("讀取 log 中…");
        new Thread(() -> {
            String output;
            try {
                Process process = Runtime.getRuntime().exec(new String[]{
                        "su", "-c",
                        "logcat -d -s OneUIIconShape LSPosedFramework | grep -i OneUIIconShape | tail -n 80"});
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                process.waitFor();
                output = sb.length() > 0 ? sb.toString() : "（log 為空，請先清除 DB 並回主畫面讓圖示重生）";
            } catch (Throwable t) {
                output = "讀取 log 失敗：" + t.getMessage();
            }
            String result = output;
            runOnUiThread(() -> resultView.setText(result));
        }).start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
