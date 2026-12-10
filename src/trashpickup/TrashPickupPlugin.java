// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package trashpickup;

import java.util.Map;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Trash Pickup: brings the Trash pickup card for native dashboards. The card's templates draw the pill and its
 * popup; this plugin reads the pickup calendar in Home Assistant and publishes the pickups as card data.
 */
public final class TrashPickupPlugin implements KioskPlugin {
    private Hub hub;

    @Override public void start(PluginHost host, Map<String, Object> settings) {
        hub = new Hub(host);
        hub.start(settings);
    }

    @Override public void configure(Map<String, Object> settings) {
        if (hub != null) hub.configure(settings);
    }

    @Override public void execute(String command, Map<String, Object> arguments) {
        if (hub != null) hub.execute(command);
    }

    @Override public void onEvent(String event, Map<String, Object> payload) {
        if (hub != null) hub.onEvent(event, payload);
    }

    @Override public void stop() {
        if (hub != null) hub.stop();
        hub = null;
    }
}
