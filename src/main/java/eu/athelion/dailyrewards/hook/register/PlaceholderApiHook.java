package eu.athelion.dailyrewards.hook.register;

import eu.athelion.dailyrewards.hook.Hook;
import eu.athelion.dailyrewards.hook.papiresolver.PAPIRegister;
import eu.athelion.dailyrewards.util.VersionUtil;
import org.jetbrains.annotations.Nullable;

public class PlaceholderApiHook implements Hook<PlaceholderApiHook> {
    private boolean isHooked = false;
    private PAPIRegister expansion;

    @Override
    public void register() {
        if (VersionUtil.isLoaded("PlaceholderAPI")) {
            expansion = new PAPIRegister();
            expansion.register();
            isHooked = true;
        }
    }

    /**
     * The expansion persists through /papi reload, so it has to be removed by
     * hand when the plugin is disabled; it would keep answering with the data of
     * a plugin instance that no longer runs.
     */
    public void unregister() {
        if (expansion == null) return;
        try {
            expansion.unregister();
        } catch (RuntimeException | LinkageError ignored) {
            // PlaceholderAPI is already disabled or too old to unregister.
        }
        expansion = null;
        isHooked = false;
    }

    @Override
    public boolean isOn() {
        return isHooked;
    }

    @Nullable
    @Override
    public PlaceholderApiHook getApi() {
        return isHooked ? this : null;
    }
}
