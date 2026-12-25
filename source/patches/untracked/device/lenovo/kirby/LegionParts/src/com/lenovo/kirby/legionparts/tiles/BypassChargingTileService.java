package com.lenovo.kirby.legionparts.tiles;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class BypassChargingTileService extends TileService {
    private final ContentObserver mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            updateTile();
        }
    };

    @Override
    public void onStartListening() {
        super.onStartListening();
        ContentResolver cr = getContentResolver();
        for (String key : new String[]{
                LegionSettingsStore.KEY_BYPASS_MANUAL,
                LegionSettingsStore.KEY_CHARGING_REASON}) {
            cr.registerContentObserver(
                    Settings.Secure.getUriFor(key), false, mObserver, UserHandle.USER_ALL);
        }
        updateTile();
    }

    @Override
    public void onStopListening() {
        getContentResolver().unregisterContentObserver(mObserver);
        super.onStopListening();
    }

    @Override
    public void onClick() {
        super.onClick();
        boolean cur = LegionSettingsStore.getSecureBool(
                this, LegionSettingsStore.KEY_BYPASS_MANUAL, false);
        LegionSettingsStore.putSecureBool(
                this, LegionSettingsStore.KEY_BYPASS_MANUAL, !cur);
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean manual = LegionSettingsStore.getSecureBool(
                this, LegionSettingsStore.KEY_BYPASS_MANUAL, false);
        String reason = LegionSettingsStore.getSecureString(
                this, LegionSettingsStore.KEY_CHARGING_REASON, "normal");
        boolean active = manual || "bypass_manual".equals(reason) || "bypass_game".equals(reason);
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.tile_bypass_label));
        tile.setSubtitle(getString(active ? R.string.status_on : R.string.status_off));
        tile.updateTile();
    }
}
