package com.wifiband.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    private static final int BAND_24 = 24, BAND_5 = 5, BAND_6 = 6, BAND_NONE = 0;
    private static final int REQ_LOC = 42;

    private static final int C_TEXT = 0xFF1B1F3B, C_SUB = 0xFF5F6478, C_GREY = 0xFF9AA0B4;
    private static final int C_24 = 0xFFE8833A, C_5 = 0xFF1E88E5, C_6 = 0xFF8E44AD;
    private static final int C_PRIMARY = 0xFF2F3A8F, C_OK = 0xFF2E7D32, C_WARN = 0xFFC62828;

    private WifiManager wm;
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextView tvCurSsid, tvCurBand, tvCurDetails, tvCurLock, tvStatus, tvHint;
    private LinearLayout cardHint, boxPwd, listAps;
    private Button btnHint, btn24, btn5, btn6, btnAuto;
    private EditText etPwd;
    private Spinner spSsid;
    private ArrayAdapter<String> ssidAdapter;
    private final List<String> ssidKeys = new ArrayList<>();
    private Runnable hintAction;

    private final Map<String, List<ScanResult>> bySsid = new HashMap<>();
    private String selectedSsid;
    private String pendingSsid, pendingBssid;
    private int pendingBand;
    private long pendingSince;

    private final BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refreshScan(); }
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            updateCurrent();
            handler.postDelayed(this, 2000);
        }
    };

    // ------------------------------------------------------------------ cycle de vie

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        prefs = getSharedPreferences("wifiband", MODE_PRIVATE);
        setContentView(buildUi());
        renderSelected();
        if (!hasLocPerm()) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
        }
        if (!prefs.getBoolean("help_seen", false)) {
            prefs.edit().putBoolean("help_seen", true).apply();
            showHelp();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(scanReceiver, new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
        startScan(false);
        refreshScan();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        try { unregisterReceiver(scanReceiver); } catch (Exception ignored) {}
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req == REQ_LOC && hasLocPerm()) { startScan(false); refreshScan(); }
        updateCurrent();
    }

    // ------------------------------------------------------------------ menu

    @Override
    public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Comment ça marche ?");
        m.add(0, 2, 0, "Paramètres Wi-Fi d'Android");
        m.add(0, 3, 0, "Oublier le mot de passe enregistré");
        m.add(0, 4, 0, "Supprimer le profil de l'appli");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem it) {
        switch (it.getItemId()) {
            case 1: showHelp(); return true;
            case 2: startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); return true;
            case 3:
                if (selectedSsid != null) {
                    prefs.edit().remove("pwd_" + selectedSsid).apply();
                    status("Mot de passe oublié pour « " + selectedSsid + " ».", C_SUB);
                    renderSelected();
                }
                return true;
            case 4: deleteProfile(); return true;
        }
        return super.onOptionsItemSelected(it);
    }

    // ------------------------------------------------------------------ interface

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(14), dp(14), dp(24));
        sv.addView(root);

        // Alerte (permission, localisation, Wi-Fi coupé)
        cardHint = card(root);
        cardHint.setBackground(rounded(0xFFFFF4E5, 14));
        tvHint = text(cardHint, "", 14, 0xFF8A4B00, false);
        btnHint = flatButton("Corriger", C_PRIMARY);
        btnHint.setOnClickListener(v -> { if (hintAction != null) hintAction.run(); });
        cardHint.addView(btnHint, wrap());
        cardHint.setVisibility(View.GONE);

        // Connexion actuelle
        LinearLayout c1 = card(root);
        label(c1, "CONNEXION ACTUELLE");
        tvCurSsid = text(c1, "-", 22, C_TEXT, true);
        tvCurBand = new TextView(this);
        tvCurBand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvCurBand.setTypeface(Typeface.DEFAULT_BOLD);
        tvCurBand.setTextColor(Color.WHITE);
        tvCurBand.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout.LayoutParams lpBadge = wrap();
        lpBadge.topMargin = dp(6);
        c1.addView(tvCurBand, lpBadge);
        tvCurDetails = text(c1, "", 14, C_SUB, false);
        tvCurLock = text(c1, "", 13, C_PRIMARY, false);

        // Choix de la bande
        LinearLayout c2 = card(root);
        label(c2, "CHOISIR LA BANDE");
        spSsid = new Spinner(this);
        ssidAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, new ArrayList<String>());
        ssidAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spSsid.setAdapter(ssidAdapter);
        spSsid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= ssidKeys.size()) return;
                String k = ssidKeys.get(pos);
                if (!k.equals(selectedSsid)) { selectedSsid = k; renderSelected(); }
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        c2.addView(spSsid, match());

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpRow = match();
        lpRow.topMargin = dp(10);
        c2.addView(row, lpRow);
        btn24 = bandButton("2,4 GHz", C_24);
        btn5 = bandButton("5 GHz", C_5);
        btn6 = bandButton("6 GHz", C_6);
        row.addView(btn24, weight());
        row.addView(btn5, weight());
        row.addView(btn6, weight());
        btn24.setOnClickListener(v -> applyBand(BAND_24));
        btn5.setOnClickListener(v -> applyBand(BAND_5));
        btn6.setOnClickListener(v -> applyBand(BAND_6));

        btnAuto = flatButton("Auto : laisser Android choisir", C_PRIMARY);
        btnAuto.setOnClickListener(v -> {
            if (selectedSsid != null) applyLock(selectedSsid, null, BAND_NONE);
        });
        LinearLayout.LayoutParams lpAuto = match();
        lpAuto.topMargin = dp(6);
        c2.addView(btnAuto, lpAuto);

        boxPwd = new LinearLayout(this);
        boxPwd.setOrientation(LinearLayout.VERTICAL);
        boxPwd.setPadding(0, dp(8), 0, 0);
        c2.addView(boxPwd, match());
        text(boxPwd, "Mot de passe du réseau (demandé une seule fois, stocké chiffré sur le téléphone)", 13, C_SUB, false);
        etPwd = new EditText(this);
        etPwd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPwd.setHint("Mot de passe Wi-Fi");
        etPwd.setSingleLine(true);
        boxPwd.addView(etPwd, match());
        CheckBox cbShow = new CheckBox(this);
        cbShow.setText("Afficher");
        cbShow.setOnCheckedChangeListener((b, on) -> {
            etPwd.setInputType(InputType.TYPE_CLASS_TEXT | (on
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            etPwd.setSelection(etPwd.getText().length());
        });
        boxPwd.addView(cbShow, wrap());

        tvStatus = text(c2, "", 14, C_SUB, false);

        // Emetteurs
        LinearLayout c3 = card(root);
        label(c3, "ÉMETTEURS DÉTECTÉS");
        text(c3, "Touchez un émetteur pour vous y verrouiller.", 13, C_SUB, false);
        listAps = new LinearLayout(this);
        listAps.setOrientation(LinearLayout.VERTICAL);
        c3.addView(listAps, match());
        Button btnScan = flatButton("Relancer la recherche", C_PRIMARY);
        btnScan.setOnClickListener(v -> startScan(true));
        c3.addView(btnScan, wrap());

        TextView help = text(root, "Comment ça marche ?", 14, C_PRIMARY, true);
        help.setGravity(Gravity.CENTER);
        help.setPadding(0, dp(8), 0, dp(8));
        help.setOnClickListener(v -> showHelp());

        return sv;
    }

    // ------------------------------------------------------------------ etat courant

    private void updateCurrent() {
        if (!wm.isWifiEnabled()) {
            showHint("Le Wi-Fi est désactivé.", "Activer le Wi-Fi", () -> {
                if (!wm.setWifiEnabled(true)) startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
            });
        } else if (!hasLocPerm()) {
            showHint("Android exige l'autorisation de localisation pour lister les réseaux Wi-Fi. "
                    + "Aucune position n'est enregistrée ni envoyée.", "Autoriser", () ->
                    requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC));
        } else if (!isLocationOn()) {
            showHint("Activez la localisation du téléphone : sans elle, Android masque les réseaux Wi-Fi.",
                    "Ouvrir les réglages", () ->
                    startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));
        } else {
            cardHint.setVisibility(View.GONE);
        }

        WifiInfo info = wm.isWifiEnabled() ? wm.getConnectionInfo() : null;
        String ssid = info == null ? null : clean(info.getSSID());
        boolean connected = info != null && info.getNetworkId() != -1 && ssid != null;

        if (!connected) {
            tvCurSsid.setText(wm.isWifiEnabled() ? "Non connecté" : "Wi-Fi désactivé");
            badge(BAND_NONE, "Aucune bande");
            tvCurDetails.setText("");
            tvCurLock.setText("");
        } else {
            int f = info.getFrequency();
            int band = bandOf(f);
            tvCurSsid.setText(ssid);
            badge(band, bandLabel(band));
            int rssi = info.getRssi();
            tvCurDetails.setText(String.format(Locale.FRANCE,
                    "Canal %d · %d MHz · %d dBm (%s) · %d Mbit/s\nÉmetteur %s",
                    channelOf(f), f, rssi, quality(rssi), info.getLinkSpeed(), info.getBSSID()));
            int ourId = prefs.getInt("net_" + ssid, -1);
            if (ourId == info.getNetworkId()) {
                String lock = prefs.getString("lock_" + ssid, null);
                tvCurLock.setText(lock == null
                        ? "Profil de l'appli · mode Auto"
                        : "Verrouillé par l'appli sur " + lock);
            } else {
                tvCurLock.setText("Profil Android · bande choisie par le système");
            }
        }

        if (pendingSsid != null) {
            long el = SystemClock.elapsedRealtime() - pendingSince;
            boolean ok = connected && pendingSsid.equals(ssid)
                    && (pendingBssid == null || pendingBssid.equalsIgnoreCase(info.getBSSID()));
            if (ok) {
                status("✓ Connecté à « " + ssid + " » en " + bandLabel(bandOf(info.getFrequency())) + ".", C_OK);
                pendingSsid = null;
            } else if (el > 25000) {
                status("Pas de connexion après 25 s. Vérifiez le mot de passe (menu ⋮ > Oublier le mot de passe) "
                        + "ou rapprochez-vous de l'émetteur" + (pendingBand == BAND_NONE ? "" : " " + bandLabel(pendingBand)) + ".", C_WARN);
                pendingSsid = null;
            }
        }
    }

    // ------------------------------------------------------------------ scan

    private void startScan(boolean manual) {
        if (!hasLocPerm() || !wm.isWifiEnabled()) return;
        boolean ok;
        try { ok = wm.startScan(); } catch (Exception e) { ok = false; }
        if (manual) {
            status(ok ? "Recherche en cours…"
                    : "Android limite les recherches (4 toutes les 2 min). Derniers résultats affichés.", C_SUB);
        }
    }

    private void refreshScan() {
        if (!hasLocPerm()) return;
        List<ScanResult> res;
        try { res = wm.getScanResults(); } catch (SecurityException e) { return; }
        bySsid.clear();
        if (res != null) {
            for (ScanResult r : res) {
                if (r.SSID == null || r.SSID.isEmpty()) continue;
                List<ScanResult> l = bySsid.get(r.SSID);
                if (l == null) { l = new ArrayList<>(); bySsid.put(r.SSID, l); }
                l.add(r);
            }
        }
        final String cur = currentSsid();
        List<String> keys = new ArrayList<>(bySsid.keySet());
        Collections.sort(keys, (a, b) -> {
            if (a.equals(cur)) return -1;
            if (b.equals(cur)) return 1;
            int ba = bandCount(a), bb = bandCount(b);
            if (ba != bb) return bb - ba;
            return Integer.compare(bestLevel(b), bestLevel(a));
        });
        if (selectedSsid == null || !bySsid.containsKey(selectedSsid)) {
            selectedSsid = keys.isEmpty() ? null : keys.get(0);
        }
        ssidKeys.clear();
        ssidKeys.addAll(keys);
        List<String> labels = new ArrayList<>();
        for (String k : keys) labels.add(k + "   (" + bandsText(k) + ")");
        ssidAdapter.clear();
        ssidAdapter.addAll(labels);
        ssidAdapter.notifyDataSetChanged();
        int idx = selectedSsid == null ? -1 : ssidKeys.indexOf(selectedSsid);
        if (idx >= 0) spSsid.setSelection(idx);
        renderSelected();
    }

    private void renderSelected() {
        listAps.removeAllViews();
        List<ScanResult> l = selectedSsid == null ? null : bySsid.get(selectedSsid);
        if (l == null || l.isEmpty()) {
            text(listAps, "Aucun réseau détecté pour l'instant.", 14, C_SUB, false);
            enableBand(btn24, false); enableBand(btn5, false); btn6.setVisibility(View.GONE);
            btnAuto.setEnabled(false);
            boxPwd.setVisibility(View.GONE);
            return;
        }
        WifiInfo info = wm.getConnectionInfo();
        String curBssid = info == null ? null : info.getBSSID();
        String lock = prefs.getString("lock_" + selectedSsid, null);

        int[] bands = {BAND_24, BAND_5, BAND_6};
        for (int band : bands) {
            List<ScanResult> g = new ArrayList<>();
            for (ScanResult r : l) if (bandOf(r.frequency) == band) g.add(r);
            if (g.isEmpty()) continue;
            Collections.sort(g, (a, b) -> Integer.compare(b.level, a.level));
            TextView h = text(listAps, bandLabel(band), 15, bandColor(band), true);
            h.setPadding(0, dp(10), 0, dp(2));
            for (int i = 0; i < g.size(); i++) {
                ScanResult r = g.get(i);
                listAps.addView(apRow(r, i == 0,
                        r.BSSID.equalsIgnoreCase(curBssid), r.BSSID.equalsIgnoreCase(lock)));
            }
        }
        enableBand(btn24, hasBand(selectedSsid, BAND_24));
        enableBand(btn5, hasBand(selectedSsid, BAND_5));
        boolean has6 = hasBand(selectedSsid, BAND_6);
        btn6.setVisibility(has6 ? View.VISIBLE : View.GONE);
        enableBand(btn6, has6);
        btnAuto.setEnabled(true);
        boxPwd.setVisibility(needsPassword(selectedSsid) ? View.VISIBLE : View.GONE);
    }

    private View apRow(final ScanResult r, boolean best, boolean current, boolean locked) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),
                rounded(current ? 0xFFE8EAF6 : 0xFFF7F8FB, 10), null));
        LinearLayout.LayoutParams lp = match();
        lp.topMargin = dp(4);
        row.setLayoutParams(lp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        StringBuilder t = new StringBuilder("Canal " + channelOf(r.frequency) + " · " + r.frequency + " MHz");
        if (best) t.append("  ★");
        text(left, t.toString(), 15, C_TEXT, true);
        StringBuilder s = new StringBuilder(r.BSSID);
        if (current) s.append(" · connecté");
        if (locked) s.append(" · verrouillé");
        text(left, s.toString(), 12, C_SUB, false);

        TextView sig = new TextView(this);
        sig.setText(r.level + " dBm\n" + quality(r.level));
        sig.setGravity(Gravity.END);
        sig.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sig.setTextColor(r.level >= -67 ? C_OK : (r.level >= -75 ? C_24 : C_WARN));
        row.addView(sig, wrap());

        row.setOnClickListener(v -> applyLock(r.SSID, r.BSSID, bandOf(r.frequency)));
        return row;
    }

    // ------------------------------------------------------------------ connexion

    private void applyBand(int band) {
        if (selectedSsid == null) return;
        ScanResult best = null;
        List<ScanResult> l = bySsid.get(selectedSsid);
        if (l != null) for (ScanResult r : l) {
            if (bandOf(r.frequency) == band && (best == null || r.level > best.level)) best = r;
        }
        if (best == null) {
            status("Aucun émetteur " + bandLabel(band) + " détecté pour ce réseau.", C_WARN);
            return;
        }
        applyLock(selectedSsid, best.BSSID, band);
    }

    /** bssid == null : mode Auto (profil de l'appli sans verrou). */
    private void applyLock(String ssid, String bssid, int band) {
        List<ScanResult> l = bySsid.get(ssid);
        if (l == null || l.isEmpty()) { status("Réseau hors de portée.", C_WARN); return; }
        if (!wm.isWifiEnabled()) { status("Activez d'abord le Wi-Fi.", C_WARN); return; }
        String sec = security(strongest(l));
        if ("EAP".equals(sec)) { status("Réseaux d'entreprise (EAP) non pris en charge.", C_WARN); return; }
        if ("SAE".equals(sec) && Build.VERSION.SDK_INT < 29) {
            status("WPA3 seul : nécessite Android 10 ou plus.", C_WARN); return;
        }

        String pwd = null;
        if (!"OPEN".equals(sec)) {
            String typed = etPwd.getText().toString();
            pwd = typed.isEmpty() ? Crypto.decrypt(prefs.getString("pwd_" + ssid, null)) : typed;
            if (pwd == null || pwd.isEmpty()) {
                boxPwd.setVisibility(View.VISIBLE);
                etPwd.requestFocus();
                status("Saisissez le mot de passe du réseau « " + ssid + " ».", C_WARN);
                return;
            }
            if (!"WEP".equals(sec) && !validPsk(pwd)) {
                status("Mot de passe invalide (8 à 63 caractères).", C_WARN);
                return;
            }
        }

        int oldId = prefs.getInt("net_" + ssid, -1);
        if (oldId >= 0) wm.removeNetwork(oldId);

        WifiConfiguration c = buildConfig(ssid, sec, pwd);
        c.BSSID = bssid;
        int id = wm.addNetwork(c);
        if (id < 0) {
            prefs.edit().remove("net_" + ssid).apply();
            showConflict(ssid);
            return;
        }
        SharedPreferences.Editor e = prefs.edit().putInt("net_" + ssid, id);
        if (bssid == null) e.remove("lock_" + ssid);
        else e.putString("lock_" + ssid, bssid.toLowerCase(Locale.ROOT));
        if (pwd != null) {
            String enc = Crypto.encrypt(pwd);
            if (enc != null) e.putString("pwd_" + ssid, enc);
        }
        e.apply();
        etPwd.setText("");

        boolean ok = wm.enableNetwork(id, true);
        wm.reconnect();
        if (!ok) { status("Android a refusé d'activer le profil.", C_WARN); return; }

        pendingSsid = ssid;
        pendingBssid = bssid;
        pendingBand = band;
        pendingSince = SystemClock.elapsedRealtime();
        status(bssid == null
                ? "Connexion en mode Auto…"
                : "Connexion en " + bandLabel(band) + " sur " + bssid + "…", C_SUB);
        renderSelected();
    }

    private WifiConfiguration buildConfig(String ssid, String sec, String pwd) {
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = "\"" + ssid + "\"";
        switch (sec) {
            case "SAE":
                if (Build.VERSION.SDK_INT >= 29) c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.SAE);
                c.preSharedKey = quotePsk(pwd);
                break;
            case "PSK":
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
                c.preSharedKey = quotePsk(pwd);
                break;
            case "WEP":
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
                c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
                c.wepKeys[0] = pwd.matches("[0-9A-Fa-f]{10}|[0-9A-Fa-f]{26}") ? pwd : "\"" + pwd + "\"";
                c.wepTxKeyIndex = 0;
                break;
            default:
                c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
        }
        return c;
    }

    private void deleteProfile() {
        if (selectedSsid == null) return;
        int id = prefs.getInt("net_" + selectedSsid, -1);
        if (id >= 0) wm.removeNetwork(id);
        prefs.edit().remove("net_" + selectedSsid).remove("lock_" + selectedSsid)
                .remove("pwd_" + selectedSsid).apply();
        status("Profil supprimé. Reconnectez-vous depuis les paramètres Wi-Fi d'Android si besoin.", C_SUB);
        renderSelected();
    }

    // ------------------------------------------------------------------ dialogues

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Comment ça marche ?")
                .setMessage("Votre box diffuse le même nom de réseau sur deux émetteurs : un en 2,4 GHz "
                        + "(portée) et un en 5 GHz (débit). Android choisit seul et ne laisse pas une appli "
                        + "modifier un réseau qu'il a enregistré lui-même.\n\n"
                        + "L'appli crée donc son propre profil pour ce réseau, verrouillé sur l'émetteur choisi.\n\n"
                        + "Première utilisation (une seule fois) :\n"
                        + "1. Paramètres > Wi-Fi > votre réseau > Oublier.\n"
                        + "2. Revenez ici, choisissez la bande, saisissez le mot de passe.\n\n"
                        + "Ensuite, un appui suffit pour basculer. « Auto » rend le choix à Android.\n\n"
                        + "Mot de passe : chiffré sur le téléphone (Android Keystore), jamais affiché ni envoyé.\n\n"
                        + "Limites :\n"
                        + "· si la box fait du « band steering », elle peut renvoyer le téléphone vers l'autre bande : "
                        + "désactivez cette option dans la box ;\n"
                        + "· en mode verrouillé, pas de bascule automatique si vous vous éloignez : repassez en Auto ;\n"
                        + "· désinstaller l'appli supprime son profil Wi-Fi.")
                .setPositiveButton("Compris", null)
                .show();
    }

    private void showConflict(String ssid) {
        new AlertDialog.Builder(this)
                .setTitle("Réseau déjà enregistré par Android")
                .setMessage("Android a déjà « " + ssid + " » dans ses réseaux enregistrés et interdit à "
                        + "une appli de le modifier.\n\nÀ faire une seule fois : Paramètres > Wi-Fi > « "
                        + ssid + " » > Oublier, puis revenez dans l'appli et choisissez la bande.")
                .setPositiveButton("Ouvrir les paramètres Wi-Fi",
                        (d, w) -> startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)))
                .setNegativeButton("Annuler", null)
                .show();
        status("Oubliez d'abord « " + ssid + " » dans les paramètres Wi-Fi d'Android.", C_WARN);
    }

    private void showHint(String msg, String action, Runnable r) {
        tvHint.setText(msg);
        btnHint.setText(action);
        hintAction = r;
        cardHint.setVisibility(View.VISIBLE);
    }

    private void status(String msg, int color) {
        tvStatus.setText(msg);
        tvStatus.setTextColor(color);
        tvStatus.setPadding(0, dp(8), 0, 0);
    }

    // ------------------------------------------------------------------ utilitaires wifi

    private static int bandOf(int f) {
        if (f <= 0) return BAND_NONE;
        if (f < 3000) return BAND_24;
        if (f < 5925) return BAND_5;
        return BAND_6;
    }

    private static int channelOf(int f) {
        if (f == 2484) return 14;
        if (f < 3000) return (f - 2407) / 5;
        if (f < 5925) return (f - 5000) / 5;
        return (f - 5950) / 5;
    }

    private static String bandLabel(int band) {
        switch (band) {
            case BAND_24: return "2,4 GHz";
            case BAND_5: return "5 GHz";
            case BAND_6: return "6 GHz";
            default: return "Auto";
        }
    }

    private static int bandColor(int band) {
        switch (band) {
            case BAND_24: return C_24;
            case BAND_5: return C_5;
            case BAND_6: return C_6;
            default: return C_GREY;
        }
    }

    private static String quality(int rssi) {
        if (rssi >= -55) return "excellent";
        if (rssi >= -67) return "bon";
        if (rssi >= -75) return "moyen";
        return "faible";
    }

    private static String security(ScanResult r) {
        String c = r.capabilities == null ? "" : r.capabilities;
        if (c.contains("EAP")) return "EAP";
        if (c.contains("PSK")) return "PSK";
        if (c.contains("SAE")) return "SAE";
        if (c.contains("WEP")) return "WEP";
        return "OPEN";
    }

    private static boolean validPsk(String p) {
        return (p.length() >= 8 && p.length() <= 63) || p.matches("[0-9A-Fa-f]{64}");
    }

    private static String quotePsk(String p) {
        if (p == null) return null;
        return p.matches("[0-9A-Fa-f]{64}") ? p : "\"" + p + "\"";
    }

    private static ScanResult strongest(List<ScanResult> l) {
        ScanResult b = l.get(0);
        for (ScanResult r : l) if (r.level > b.level) b = r;
        return b;
    }

    private static String clean(String s) {
        if (s == null || s.equals("<unknown ssid>")) return null;
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
        return s.isEmpty() ? null : s;
    }

    private String currentSsid() {
        try {
            WifiInfo i = wm.getConnectionInfo();
            return i == null ? null : clean(i.getSSID());
        } catch (Exception e) {
            return null;
        }
    }

    private boolean hasBand(String ssid, int band) {
        List<ScanResult> l = bySsid.get(ssid);
        if (l != null) for (ScanResult r : l) if (bandOf(r.frequency) == band) return true;
        return false;
    }

    private int bandCount(String ssid) {
        int n = 0;
        if (hasBand(ssid, BAND_24)) n++;
        if (hasBand(ssid, BAND_5)) n++;
        if (hasBand(ssid, BAND_6)) n++;
        return n;
    }

    private String bandsText(String ssid) {
        List<String> p = new ArrayList<>();
        if (hasBand(ssid, BAND_24)) p.add("2,4");
        if (hasBand(ssid, BAND_5)) p.add("5");
        if (hasBand(ssid, BAND_6)) p.add("6");
        return android.text.TextUtils.join(" + ", p) + " GHz";
    }

    private int bestLevel(String ssid) {
        List<ScanResult> l = bySsid.get(ssid);
        return l == null || l.isEmpty() ? -200 : strongest(l).level;
    }

    private boolean needsPassword(String ssid) {
        List<ScanResult> l = bySsid.get(ssid);
        if (l == null || l.isEmpty()) return false;
        if ("OPEN".equals(security(strongest(l)))) return false;
        return Crypto.decrypt(prefs.getString("pwd_" + ssid, null)) == null;
    }

    private boolean hasLocPerm() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isLocationOn() {
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return true;
        if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    // ------------------------------------------------------------------ utilitaires UI

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(rounded(Color.WHITE, 16));
        c.setElevation(dp(2));
        LinearLayout.LayoutParams lp = match();
        lp.bottomMargin = dp(12);
        parent.addView(c, lp);
        return c;
    }

    private void label(LinearLayout p, String s) {
        TextView t = text(p, s, 12, C_GREY, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 0, 0, dp(4));
    }

    private TextView text(LinearLayout p, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        p.addView(t, match());
        return t;
    }

    private void badge(int band, String s) {
        tvCurBand.setText(s);
        tvCurBand.setBackground(rounded(bandColor(band), 20));
    }

    private Button bandButton(String s, int color) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), rounded(color, 12), null));
        b.setStateListAnimator(null);
        b.setPadding(0, dp(14), 0, dp(14));
        return b;
    }

    private Button flatButton(String s, int color) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(color);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        return b;
    }

    private void enableBand(Button b, boolean on) {
        b.setEnabled(on);
        b.setAlpha(on ? 1f : 0.35f);
    }

    private LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        return lp;
    }
}
