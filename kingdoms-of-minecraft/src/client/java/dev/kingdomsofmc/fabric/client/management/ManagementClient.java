package dev.kingdomsofmc.fabric.client.management;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kingdomsofmc.fabric.CommandStick;
import dev.kingdomsofmc.fabric.client.blueprint.BlueprintPreview;
import dev.kingdomsofmc.fabric.management.net.BlueprintVisuals;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.BlueprintMaterials;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.BlueprintProjects;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Feedback;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Material;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Snapshot;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;

/** Receives management views and emits only explicit UI requests. */
public final class ManagementClient {
    private static Snapshot snapshot;
    private static BlueprintMaterials blueprintMaterials;
    private static UUID dismissed;
    private static int sequence;
    private static int lastResponse;
    private static boolean worldMode;
    private static boolean escapeDown;
    private static boolean blueprintWorld;
    private static int blueprintWorldRequest;
    private static boolean showingBlueprintSite;
    private static boolean returnToBlueprint;

    private ManagementClient() {}

    public static void registerReceivers() {
        ClientPlayNetworking.registerGlobalReceiver(Snapshot.TYPE,
                (payload, context) -> receive(context.client(), payload));
        ClientPlayNetworking.registerGlobalReceiver(Feedback.TYPE,
                (payload, context) -> receive(context.client(), payload));
        ClientPlayNetworking.registerGlobalReceiver(BlueprintVisuals.TYPE,
                (payload, context) -> receive(context.client(), payload));
        ClientPlayNetworking.registerGlobalReceiver(BlueprintMaterials.TYPE,
                (payload, context) -> receive(context.client(), payload));
        ClientPlayNetworking.registerGlobalReceiver(BlueprintProjects.TYPE,
                (payload, context) -> receive(context.client(), payload));
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> reset(client));
        ClientTickEvents.END_CLIENT_TICK.register(ManagementClient::checkWorldEscape);
    }

    static int send(Snapshot view, String action, String subject, List<String> arguments, boolean confirmed) {
        var client = Minecraft.getInstance();
        if (client.getConnection() == null || !ClientPlayNetworking.canSend(Request.TYPE)) {
            return 0;
        }
        int request = ++sequence;
        if (action.equals("blueprint_select") || action.equals("blueprint_show")) {
            blueprintWorldRequest = request;
            showingBlueprintSite = action.equals("blueprint_show");
        }
        ClientPlayNetworking.send(new Request(view.session(), view.revision(), request, action, subject,
                arguments, confirmed));
        return request;
    }

    static void dismiss(Snapshot view) {
        dismissed = view.session();
        if (view.cancelOnEscape() || worldMode || materialsMatch(view) || viewingProjects(view)) {
            send(view, "cancel", "", List.of(), false);
            clearBlueprint(Minecraft.getInstance());
        }
        worldMode = false;
        returnToBlueprint = false;
    }

    private static void receive(Minecraft client, Snapshot view) {
        boolean sameSession = snapshot != null && snapshot.session().equals(view.session());
        if (sameSession && (dismissed != null && dismissed.equals(view.session())
                || view.revision() < snapshot.revision())) {
            return;
        }
        snapshot = view;
        if (!materialsMatch(view)) blueprintMaterials = null;
        dismissed = null;
        worldMode = false;
        returnToBlueprint = false;
        if (!sameSession) {
            clearBlueprint(client);
            sequence = 0;
            lastResponse = 0;
            blueprintWorldRequest = 0;
        }
        if (sameSession && client.gui.screen() instanceof ManagementScreen screen) {
            screen.update(view);
        } else {
            client.gui.setScreen(new ManagementScreen(view));
        }
    }

    private static void receive(Minecraft client, Feedback feedback) {
        if (snapshot == null || !snapshot.session().equals(feedback.session())
                || feedback.sequence() != 0 && feedback.sequence() <= lastResponse) {
            return;
        }
        lastResponse = Math.max(lastResponse, feedback.sequence());
        if (dismissed != null && dismissed.equals(feedback.session())) {
            if (feedback.close() && feedback.cancelOnEscape()) {
                send(snapshot, "cancel", "", List.of(), false);
            }
            return;
        }
        if (feedback.close()) {
            worldMode = feedback.cancelOnEscape();
            blueprintWorld = worldMode && feedback.sequence() == blueprintWorldRequest;
            returnToBlueprint = blueprintWorld && showingBlueprintSite;
            if (client.gui.screen() instanceof ManagementScreen) {
                client.gui.setScreen(null);
            }
        } else if (client.gui.screen() instanceof ManagementScreen screen) {
            screen.showFeedback(feedback);
            return;
        } else {
            worldMode = feedback.cancelOnEscape();
        }
        if (!feedback.message().getString().isBlank()) {
            client.gui.hud.setOverlayMessage(feedback.message(), false);
        }
    }

    private static void checkWorldEscape(Minecraft client) {
        boolean pressed = InputConstants.isKeyDown(InputConstants.KEY_ESCAPE);
        boolean putAway = blueprintWorld && client.player != null && !CommandStick.isStick(client.player.getMainHandItem())
                && !CommandStick.isStick(client.player.getOffhandItem());
        if ((putAway || pressed && !escapeDown) && worldMode && snapshot != null
                && (client.gui.screen() == null || client.gui.screen() instanceof PauseScreen)) {
            worldMode = false;
            if (!putAway && returnToBlueprint) {
                client.gui.setScreen(new ManagementScreen(snapshot));
            } else {
                send(snapshot, "cancel", "", List.of(), false);
                clearBlueprint(client);
                if (client.gui.screen() instanceof PauseScreen) client.gui.setScreen(null);
            }
            returnToBlueprint = false;
        }
        escapeDown = pressed;
    }

    private static void receive(Minecraft client, BlueprintVisuals visual) {
        if (snapshot == null || !snapshot.session().equals(visual.session()) || client.level == null) return;
        switch (visual.mode()) {
            case CLEAR -> clearBlueprint(client);
            case THUMBNAIL -> BlueprintPicture.set(client, visual);
            case PLACEMENT -> {
                BlueprintPicture.set(client, visual);
                BlueprintPreview.show(client.level, visual.origin(), visual.blocks(), visual.valid());
                blueprintWorld = true;
            }
        }
    }

    private static void receive(Minecraft client, BlueprintMaterials materials) {
        if (snapshot == null || !materials.session().equals(snapshot.session())
                || materials.revision() != snapshot.revision() || materials.session().equals(dismissed)) return;
        blueprintMaterials = materials;
        if (client.gui.screen() instanceof ManagementScreen screen) screen.updateBlueprintMaterials();
    }

    private static void receive(Minecraft client, BlueprintProjects projects) {
        if (snapshot == null || !projects.session().equals(snapshot.session())
                || projects.revision() != snapshot.revision() || projects.session().equals(dismissed)
                || projects.section().page() != Page.BUILDINGS) return;
        var sections = snapshot.sections().stream()
                .map(section -> section.page() == Page.BUILDINGS ? projects.section() : section)
                .toList();
        snapshot = new Snapshot(snapshot.session(), snapshot.revision(), snapshot.quick(), snapshot.initial(),
                snapshot.cancelOnEscape(), snapshot.realm(), snapshot.rank(), sections, snapshot.map());
        if (client.gui.screen() instanceof ManagementScreen screen) screen.updateBlueprintProjects(snapshot);
    }

    private static boolean viewingProjects(Snapshot view) {
        return view.sections().stream().filter(section -> section.page() == Page.BUILDINGS).anyMatch(section ->
                section.actions().stream().noneMatch(action -> action.id().equals("blueprint_palette") || action.id().equals("blueprint_select"))
                && section.actions().stream().anyMatch(action -> action.id().equals("blueprint_back") || action.id().equals("blueprint_projects")));
    }

    static List<Material> blueprintMaterials(Snapshot view) {
        return materialsMatch(view) ? blueprintMaterials.materials() : List.of();
    }

    private static boolean materialsMatch(Snapshot view) {
        return blueprintMaterials != null && blueprintMaterials.session().equals(view.session())
                && blueprintMaterials.revision() == view.revision();
    }

    private static void clearBlueprint(Minecraft client) {
        blueprintWorld = false;
        BlueprintPreview.clear();
        BlueprintPicture.clear(client);
    }

    private static void reset(Minecraft client) {
        clearBlueprint(client);
        BlueprintPicture.clearCatalog(client);
        snapshot = null;
        blueprintMaterials = null;
        dismissed = null;
        sequence = 0;
        lastResponse = 0;
        blueprintWorldRequest = 0;
        worldMode = false;
        escapeDown = false;
        showingBlueprintSite = false;
        returnToBlueprint = false;
    }
}
