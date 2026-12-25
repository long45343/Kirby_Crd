package com.lenovo.kirby.legionparts;

import android.content.Intent;
import android.os.Bundle;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;
import com.lenovo.kirby.legionparts.ui.AccessoriesFragment;
import com.lenovo.kirby.legionparts.ui.BatteryCareFragment;
import com.lenovo.kirby.legionparts.ui.BypassChargingFragment;
import com.lenovo.kirby.legionparts.ui.GameSpaceFragment;
import com.lenovo.kirby.legionparts.ui.MainFragment;

public class LegionPartsActivity extends CollapsingToolbarBaseActivity {
    public static final String EXTRA_PAGE = "extra_page";

    public static final String PAGE_MAIN = "main";
    public static final String PAGE_GAMESPACE = "gamespace";
    public static final String PAGE_BATTERY = "battery";
    public static final String PAGE_BYPASS = "bypass";
    public static final String PAGE_ACCESSORIES = "accessories";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getSupportFragmentManager().addOnBackStackChangedListener(this::updateTitleFromCurrent);
        if (savedInstanceState == null) {
            showRootForIntent(getIntent());
        } else {
            updateTitleFromCurrent();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showRootForIntent(intent);
    }

    private void showRootForIntent(Intent intent) {
        String page = intent != null ? intent.getStringExtra(EXTRA_PAGE) : PAGE_MAIN;
        FragmentManager fm = getSupportFragmentManager();
        fm.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        Fragment root = createFragmentForPage(page);
        fm.beginTransaction()
                .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame, root)
                .commit();
        updateTitleForFragment(root);
    }

    public void navigateTo(Fragment fragment) {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame, fragment)
                .addToBackStack(null)
                .commit();
        updateTitleForFragment(fragment);
    }

    private Fragment createFragmentForPage(String page) {
        if (PAGE_GAMESPACE.equals(page)) return new GameSpaceFragment();
        if (PAGE_BATTERY.equals(page)) return new BatteryCareFragment();
        if (PAGE_BYPASS.equals(page)) return new BypassChargingFragment();
        if (PAGE_ACCESSORIES.equals(page)) return new AccessoriesFragment();
        return new MainFragment();
    }

    private void updateTitleFromCurrent() {
        Fragment current = getSupportFragmentManager().findFragmentById(
                com.android.settingslib.collapsingtoolbar.R.id.content_frame);
        updateTitleForFragment(current);
    }

    private void updateTitleForFragment(Fragment fragment) {
        if (fragment instanceof TitledFragment) {
            setTitle(((TitledFragment) fragment).getPageTitleRes());
        } else {
            setTitle(R.string.legion_pad_title);
        }
    }

    @Override
    public boolean onNavigateUp() {
        FragmentManager fm = getSupportFragmentManager();
        if (fm.getBackStackEntryCount() > 0) {
            fm.popBackStackImmediate();
            updateTitleFromCurrent();
            return true;
        }
        finishAfterTransition();
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        FragmentManager fm = getSupportFragmentManager();
        if (fm.getBackStackEntryCount() > 0) {
            fm.popBackStackImmediate();
            updateTitleFromCurrent();
            return;
        }
        finishAfterTransition();
    }

    public interface TitledFragment {
        int getPageTitleRes();
    }
}
