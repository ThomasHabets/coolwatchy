package se.habets.watchy;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.DateFormat;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

@SuppressLint("MissingPermission") // Scan and connection start only after the runtime grant.
public class Messages extends Activity {
    private SharedPreferences prefs;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private boolean visible;
    private TextView status, count, last;
    private EditText input;
    private Button connect;
    private AlertDialog picker;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        refresh();
        if ("status".equals(key)) status.setText(prefs.getString(key, ""));
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("messages", MODE_PRIVATE);
        adapter = getSystemService(BluetoothManager.class).getAdapter();
        WatchNotifications.createChannel(this);
        WatchUi ui = new WatchUi(this);
        LinearLayout screen = ui.page();
        ui.header(screen, getString(R.string.app_name), buildVersion());

        LinearLayout connection = ui.card(screen);
        connection.addView(ui.heading("Watch connection", 17, WatchUi.INK));
        status = ui.text("", 15, WatchUi.INK);
        ui.add(connection, status, 6);
        last = ui.text("", 14, WatchUi.MUTED);
        ui.add(connection, last, 4);
        connect = ui.button(connection, "Connect", false);

        LinearLayout messages = ui.card(screen);
        messages.addView(ui.heading("Message queue", 17, WatchUi.INK));
        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Message (up to 16 characters)");
        ui.add(messages, input, 4);
        ui.button(messages, "Queue message", true).setOnClickListener(v -> enqueue());
        count = ui.text("", 14, WatchUi.MUTED);
        ui.add(messages, count, 8);

        LinearLayout controls = ui.card(screen);
        ui.button(controls, "UTC offsets", false).setOnClickListener(v -> editOffsets());
        ui.button(controls, "Firmware update", false).setOnClickListener(v -> {
            if (permitted()) startActivity(new Intent(this, FirmwareUpdate.class));
            else requestPermissions(permissions(), 1);
        });
        ui.button(controls, "Watch notifications", false).setOnClickListener(v -> notificationSettings());
        ui.button(controls, "View on GitHub", false).setOnClickListener(v -> {
            Intent repo = new Intent(Intent.ACTION_VIEW,
                android.net.Uri.parse("https://github.com/ThomasHabets/watchy-face"));
            try {
                startActivity(repo);
            } catch (ActivityNotFoundException e) {
                status.setText("A browser is required to open GitHub");
            }
        });
        connect.setOnClickListener(v -> {
            if (!permitted()) requestPermissions(permissions(), 1);
            else if (adapter != null && !adapter.isEnabled())
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            else if (!prefs.getString("watch", "").isEmpty() &&
                     !WatchDiscovery.backgroundPermitted(this))
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null)));
            else scan();
        });
        refresh();
    }
    private void notificationSettings() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!prefs.getBoolean("notification_permission_asked", false) ||
             shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            prefs.edit().putBoolean("notification_permission_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        } else {
            startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    private String buildVersion() {
        try (BufferedReader version = new BufferedReader(new InputStreamReader(
                getAssets().open("firmware.version"), StandardCharsets.UTF_8))) {
            String revision = version.readLine();
            if (revision != null && !revision.isEmpty()) {
                return "Version " + revision + ("dirty".equals(version.readLine()) ? "\ndirty" : "");
            }
        } catch (IOException error) {
            android.util.Log.w("coolwatchy", "Could not read bundled build version", error);
        }
        return "Version unavailable";
    }

    private void editOffsets() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        fields.setPadding(padding, 0, padding, 0);
        EditText main = offsetField(fields, "Main clock (automatic uses phone)", UtcOffsets.MAIN);
        EditText nyc = offsetField(fields, "NYC (automatic uses New York)", UtcOffsets.NYC);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("UTC offsets")
            .setMessage("Enter ±HH:MM. Leave a field blank for automatic time zones.")
            .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Save", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String mainValue = validatedOffset(main);
            String nycValue = validatedOffset(nyc);
            if (mainValue == null || nycValue == null) return;
            prefs.edit().putString(UtcOffsets.MAIN, mainValue).putString(UtcOffsets.NYC, nycValue).apply();
            dialog.dismiss();
        });
    }

    private EditText offsetField(LinearLayout fields, String title, String key) {
        label(fields).setText(title);
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint("Automatic");
        field.setText(prefs.getString(key, ""));
        fields.addView(field);
        return field;
    }

    private String validatedOffset(EditText field) {
        try {
            return UtcOffsets.normalize(field.getText().toString());
        } catch (IllegalArgumentException e) {
            field.setError(e.getMessage());
            return null;
        }
    }

    private TextView label(LinearLayout layout) {
        TextView view = new TextView(this);
        layout.addView(view);
        return view;
    }
    private Outbox queue() { return new Outbox(prefs.getString("queue", "")); }
    private void refresh() {
        count.setText("Queued messages: " + queue().size());
        long time = prefs.getLong("hello", 0);
        last.setText(time == 0 ? "Waiting for first hello" :
            "Last hello: " + DateFormat.getDateTimeInstance().format(new Date(time)));
    }
    private void enqueue() {
        String text = input.getText().toString();
        try {
            prefs.edit().putString("queue", queue().append(text).entries).apply();
        } catch (IllegalArgumentException e) {
            input.setError(e.getMessage());
            return;
        }
        input.setText("");
        refresh();
        WatchSession.get(this).messageQueued();
    }
    private String[] permissions() {
        return Build.VERSION.SDK_INT >= 31 ?
            new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT} :
            new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }
    private boolean permitted() {
        for (String p : permissions()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == 1 && visible) scan();
    }
    @Override protected void onStart() {
        super.onStart();
        visible = true;
        WatchSession.get(this).setForeground(true);
        prefs.registerOnSharedPreferenceChangeListener(changes);
        refresh();
        scan();
    }
    @Override protected void onStop() {
        visible = false;
        WatchSession.get(this).setForeground(false);
        if (picker != null) picker.dismiss();
        stopScan();
        prefs.unregisterOnSharedPreferenceChangeListener(changes);
        super.onStop();
    }
    private void stopScan() {
        if (scanner != null && scan != null && permitted() && adapter.isEnabled()) scanner.stopScan(scan);
        scan = null; scanner = null;
    }
    private void scan() {
        if (!visible || scan != null) return;
        connect.setEnabled(true);
        if (!permitted()) { status.setText("Tap Connect to allow Bluetooth discovery"); return; }
        if (adapter == null || !adapter.isEnabled()) { status.setText("Bluetooth is off"); return; }
        String selected = prefs.getString("watch", "");
        if (!selected.isEmpty() && WatchDiscovery.backgroundPermitted(this)) {
            int result = WatchDiscovery.register(this);
            status.setText(result == 0 || result == ScanCallback.SCAN_FAILED_ALREADY_STARTED
                ? "Press Up on the watch face, even with the app closed"
                : "Background scan failed (" + result + "). Tap Connect to retry.");
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { status.setText("Bluetooth scanner unavailable"); return; }
        status.setText(selected.isEmpty() ? "Press Up on the watch face" :
            "Foreground scan. For background discovery, allow location all the time in Settings.");
        scan = new ScanCallback() {
            @Override public void onScanFailed(int error) {
                if (scan != this) return;
                scan = null; status.setText("Scan failed (" + error + "). Tap Connect to retry.");
            }
            @Override public void onScanResult(int type, ScanResult result) {
                if (!visible || scan != this) return;
                BluetoothDevice watch = result.getDevice();
                String address = prefs.getString("watch", "");
                if (!address.isEmpty() && !watch.getAddress().equals(address)) return;
                stopScan();
                if (!address.isEmpty()) {
                    WatchSession.get(Messages.this).open(watch, () -> scan());
                    return;
                }
                picker = new AlertDialog.Builder(Messages.this).setTitle("Connect to Watchy?")
                    .setMessage(watch.getAddress()).setNegativeButton("Cancel", null)
                    .setPositiveButton("Connect", (d,w) -> {
                        prefs.edit().putString("watch", watch.getAddress()).apply();
                        WatchDiscovery.register(Messages.this);
                        WatchSession.get(Messages.this).open(watch, () -> scan());
                    }).show();
            }
        };
        scanner.startScan(Collections.singletonList(new ScanFilter.Builder()
            .setServiceUuid(new ParcelUuid(WatchSession.SERVICE)).build()), new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
    }
}
