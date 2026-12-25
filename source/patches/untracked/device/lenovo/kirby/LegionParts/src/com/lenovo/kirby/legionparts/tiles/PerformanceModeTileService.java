package com.lenovo.kirby.legionparts.tiles;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class PerformanceModeTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        int cur = LegionSettingsStore.getGameModeProp();
        int next = (cur + 1) % 4;
        LegionSettingsStore.setGameModeProp(next);
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        int mode = LegionSettingsStore.getGameModeProp();
        tile.setState(mode == 2 ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.tile_perf_label));
        int sub = mode == 1 ? R.string.perf_balanced
                : mode == 2 ? R.string.perf_performance
                : mode == 3 ? R.string.perf_powersave
                : R.string.perf_daily;
        tile.setSubtitle(getString(sub));
        tile.updateTile();
    }
}
