package com.lenovo.kirby.legionparts.tiles;

import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class OutdoorHbmTileService extends TileService {
    private final ContentObserver mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            updateTile();
        }
    };

    @Override
    public void onStartListening() {
        super.onStartListening();
        getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(LegionSettingsStore.KEY_HBM_MODE),
                false, mObserver, UserHandle.USER_ALL);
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
        int cur = LegionSettingsStore.getSecureInt(this, LegionSettingsStore.KEY_HBM_MODE, 0);
        int next = (cur + 1) % 3;
        LegionSettingsStore.putSecureInt(this, LegionSettingsStore.KEY_HBM_MODE, next);
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        int mode = LegionSettingsStore.getSecureInt(this, LegionSettingsStore.KEY_HBM_MODE, 0);
        tile.setState(mode > 0 ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.tile_hbm_label));
        tile.setSubtitle(getString(
                mode == 2 ? R.string.hbm_level_2
                        : mode == 1 ? R.string.hbm_level_1
                        : R.string.hbm_level_0));
        tile.updateTile();
    }
}
