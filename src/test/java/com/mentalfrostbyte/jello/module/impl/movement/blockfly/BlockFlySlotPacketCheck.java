package com.mentalfrostbyte.jello.module.impl.movement.blockfly;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.PlayerController;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.PacketDirection;
import net.minecraft.network.play.client.CAnimateHandPacket;
import net.minecraft.network.play.client.CHeldItemChangePacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import sun.misc.Unsafe;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowerPriority;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Exercises production slot transactions and the event bus without a window or socket. */
public final class BlockFlySlotPacketCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        heldItemChangesCommitOnceAndRollBackCancellation();
        externalCancellationCannotPoisonDeduplication();
        noneKeepsTheUsersSelection();
        switchRestoresOnPauseAndDisable();
        spoofKeepsTheServerSlotUntilRelease();
        cancelledDisableRestoreRemainsRetryable();
        liteSpoofRestoresImmediatelyAfterPlacement();
        cancelledSelectionCannotPlaceOrPoisonTheNextAttempt();
        disabledExternalPlacementsRestoreTheEntrySelection();
        changingModesReleasesThePreviousSelection();
        missingBlocksReleaseThePreparedSelection();
        System.out.println("BlockFlySlotPacketCheck: " + checks + " checks passed");
    }

    private static void heldItemChangesCommitOnceAndRollBackCancellation() throws Exception {
        try (Fixture fixture = new Fixture("Spoof")) {
            require(fixture.blockFly.sendHeldItemChange(8), "an accepted slot selection reports success");
            fixture.expectSlots(8);
            require(fixture.observer.events == 1, "an internal slot change emits exactly one event");
            fixture.expectSelection(3, 8);
            require(fixture.blockFly.sendHeldItemChange(8), "an already selected slot is a successful no-op");
            fixture.expectSlots(8);
            require(fixture.observer.events == 1, "identical selections do not emit duplicate events");
            require(!fixture.blockFly.sendHeldItemChange(-1) && !fixture.blockFly.sendHeldItemChange(9),
                    "invalid hotbar indices are rejected");
            require(fixture.observer.events == 1, "invalid selections do not reach the event bus");

            fixture.observer.cancelSlot = 7;
            require(!fixture.blockFly.sendHeldItemChange(7), "a final low-priority cancellation reports failure");
            fixture.expectSlots(8);
            fixture.expectSelection(3, 8);
            require(fixture.observer.events == 2, "a cancelled selection still emits exactly one event");
            fixture.observer.cancelSlot = -1;
            require(fixture.blockFly.sendHeldItemChange(7), "a cancelled slot is not incorrectly deduplicated on retry");
            fixture.expectSlots(8, 7);
            fixture.expectSelection(3, 7);
            fixture.blockFly.sendHeldItemChange(7);
            require(fixture.observer.events == 3, "a committed retry is deduplicated afterwards");
        }
    }

    private static void externalCancellationCannotPoisonDeduplication() throws Exception {
        try (Fixture fixture = new Fixture("None")) {
            fixture.observer.cancelSlot = 7;
            require(fixture.userSelect(7).cancelled, "the final observer cancels an external user selection");
            fixture.expectSlots();
            require(fixture.blockFly.serverSideHotbarSlot != 7,
                    "an externally cancelled selection cannot become a committed module cache");
            require(fixture.network.serverSlot == 3, "external cancellation leaves the submitted server slot unchanged");
            fixture.observer.cancelSlot = -1;
            require(fixture.blockFly.sendHeldItemChange(7), "a cancelled external selection must be sent on internal retry");
            fixture.expectSlots(7);
            fixture.expectSelection(7, 7);
            fixture.blockFly.sendHeldItemChange(7);
            fixture.expectSlots(7);
            require(fixture.observer.events == 2, "the accepted retry emits once and subsequent selections are deduplicated");
        }
    }

    private static void noneKeepsTheUsersSelection() throws Exception {
        try (Fixture fixture = new Fixture("None")) {
            fixture.prepareRepeatedly();
            fixture.expectSlots();
            fixture.expectSelection(3, 3);
            require(fixture.place().isSuccessOrConsume(), "None can place with the user's selected slot");
            fixture.expectUses(3);
            require(!fixture.userSelect(5).cancelled, "None permits a user's slot change");
            fixture.prepareRepeatedly();
            fixture.blockFly.releaseItemSpoof();
            fixture.disable();
            fixture.expectSlots(5);
            fixture.expectExternalSelection(5, 5);
            require(fixture.observer.events == 1, "None emits no automatic selection or restore packets");
        }
    }

    private static void switchRestoresOnPauseAndDisable() throws Exception {
        try (Fixture fixture = new Fixture("Switch")) {
            fixture.prepareRepeatedly();
            fixture.expectSlots(8);
            fixture.expectSelection(8, 8);
            require(fixture.place().isSuccessOrConsume(), "Switch places with the visible block slot");
            fixture.expectUses(8);
            require(!fixture.userSelect(5).cancelled, "Switch permits an explicit user slot change");
            fixture.prepareRepeatedly();
            fixture.expectSelection(8, 8);
            fixture.blockFly.releaseItemSpoof();
            fixture.blockFly.releaseItemSpoof();
            fixture.expectSlots(8, 5, 8, 3);
            fixture.expectSelection(3, 3);
            require(fixture.observer.events == 4, "Switch preparation and repeated pause emit no duplicate packets");
        }
        try (Fixture fixture = new Fixture("Switch")) {
            fixture.prepareRepeatedly();
            fixture.disable();
            fixture.expectSlots(8, 3);
            fixture.expectSelection(3, 3);
            require(fixture.observer.events == 2, "Switch restores exactly once after its listener is unregistered");
        }
    }

    private static void spoofKeepsTheServerSlotUntilRelease() throws Exception {
        try (Fixture fixture = new Fixture("Spoof")) {
            fixture.prepareRepeatedly();
            fixture.expectSelection(3, 8);
            require(fixture.place().isSuccessOrConsume() && fixture.place().isSuccessOrConsume(),
                    "continuous Spoof permits consecutive placements");
            fixture.expectUses(8, 8);
            fixture.expectSlots(8);
            fixture.expectSelection(3, 8);
            require(fixture.userSelect(5).cancelled, "vanilla selection cannot undo a prepared silent slot");
            fixture.expectSelection(5, 8);
            fixture.prepareRepeatedly();
            fixture.expectSlots(8);
            fixture.blockFly.releaseItemSpoof();
            fixture.blockFly.releaseItemSpoof();
            fixture.expectSlots(8, 5);
            fixture.expectSelection(5, 5);
            require(fixture.observer.events == 3, "Spoof emits one select, one intercepted user event, and one restore");
        }
        try (Fixture fixture = new Fixture("Spoof")) {
            fixture.prepareRepeatedly();
            fixture.userSelect(5);
            fixture.disable();
            fixture.expectSlots(8, 5);
            fixture.expectSelection(5, 5);
            require(fixture.observer.events == 3, "disable restores the latest user selection exactly once without its listener");
        }
    }

    private static void cancelledDisableRestoreRemainsRetryable() throws Exception {
        for (String mode : List.of("Switch", "Spoof", "LiteSpoof")) {
            try (Fixture fixture = new Fixture(mode)) {
                fixture.prepareRepeatedly();
                fixture.observer.cancelSlot = 3;
                if ("LiteSpoof".equals(mode)) {
                    require(fixture.place().isSuccessOrConsume(), "LiteSpoof can leave a pending restore when its immediate restore is cancelled");
                    fixture.expectUses(8);
                }
                fixture.expectSlots(8);
                fixture.stopListening();
                int eventsBeforeDisable = fixture.observer.events;
                for (int attempt = 1; attempt <= 2; attempt++) {
                    fixture.blockFly.finishItemSpoofOnDisable();
                    fixture.expectSlots(8);
                    require(fixture.inventory.currentItem == 3 && fixture.network.serverSlot == 8,
                            mode + " keeps the local restore target while the server still holds the block slot");
                    require(fixture.blockFly.serverSideHotbarSlot != 3,
                            mode + " cannot cache a cancelled restore as submitted");
                    require(controllerSlot(fixture.controller) == -1,
                            mode + " invalidates vanilla's controller cache after a cancelled disable restore");
                    require(fixture.observer.events == eventsBeforeDisable + attempt,
                            mode + " retries the pending restore on every disable finish until accepted");
                }
                fixture.observer.cancelSlot = -1;
                fixture.blockFly.finishItemSpoofOnDisable();
                fixture.expectSlots(8, 3);
                fixture.expectSelection(3, 3);
                fixture.blockFly.finishItemSpoofOnDisable();
                fixture.blockFly.sendHeldItemChange(3);
                fixture.expectSlots(8, 3);
                require(fixture.observer.events == eventsBeforeDisable + 3,
                        mode + " clears a successfully restored selection and deduplicates later finishes");
            }
        }
    }

    private static void liteSpoofRestoresImmediatelyAfterPlacement() throws Exception {
        try (Fixture fixture = new Fixture("LiteSpoof")) {
            fixture.prepareRepeatedly();
            fixture.expectSlots();
            fixture.expectSelection(3, 3);
            require(fixture.place().isSuccessOrConsume(), "LiteSpoof can select a block for one placement");
            fixture.expectUses(8);
            fixture.expectSlots(8, 3);
            fixture.expectSelection(3, 3);
            require(fixture.network.placementOrder.equals(List.of("slot:8", "use:8", "slot:3")),
                    "LiteSpoof selects before use and restores immediately afterwards");
            fixture.prepareRepeatedly();
            fixture.expectSlots(8, 3);
            fixture.controller.result = ActionResultType.FAIL;
            require(fixture.place() == ActionResultType.FAIL, "controller refusal propagates to the caller");
            fixture.expectSlots(8, 3, 8, 3);
            fixture.expectSelection(3, 3);
            require(fixture.network.animations == 1, "a refused placement does not animate a successful use");

            fixture.controller.throwOnUse = true;
            boolean threw = false;
            try {
                fixture.place();
            } catch (IllegalStateException expected) {
                threw = "placement failure".equals(expected.getMessage());
            }
            require(threw, "the fixture reached the throwing placement controller");
            fixture.expectSlots(8, 3, 8, 3, 8, 3);
            fixture.expectSelection(3, 3);
            fixture.controller.throwOnUse = false;
            fixture.controller.result = ActionResultType.SUCCESS;
            fixture.userSelect(5);
            fixture.prepareRepeatedly();
            require(fixture.place().isSuccessOrConsume(), "LiteSpoof continues after a failed placement and user slot change");
            fixture.expectSlots(8, 3, 8, 3, 8, 3, 5, 8, 5);
            fixture.expectSelection(5, 5);
            fixture.blockFly.releaseItemSpoof();
            fixture.disable();
            require(fixture.observer.events == 9, "LiteSpoof pause and disable cannot duplicate its immediate restore");
        }
    }

    private static void cancelledSelectionCannotPlaceOrPoisonTheNextAttempt() throws Exception {
        for (String mode : List.of("Switch", "Spoof", "LiteSpoof")) {
            try (Fixture fixture = new Fixture(mode)) {
                fixture.observer.cancelSlot = 8;
                fixture.prepareRepeatedly();
                fixture.expectSelection(3, 3);
                require(fixture.place() == ActionResultType.FAIL, mode + " must stop before use when its selection was cancelled");
                fixture.expectUses();
                fixture.expectSlots();
                fixture.expectSelection(3, 3);
                fixture.observer.cancelSlot = -1;
                fixture.prepareRepeatedly();
                require(fixture.place().isSuccessOrConsume(), mode + " must retry a previously cancelled selection");
                fixture.expectUses(8);
                fixture.blockFly.releaseItemSpoof();
                fixture.expectSlots(8, 3);
                fixture.expectSelection(3, 3);
            }
        }
    }

    private static void disabledExternalPlacementsRestoreTheEntrySelection() throws Exception {
        for (String mode : List.of("None", "Switch", "Spoof", "LiteSpoof")) {
            try (Fixture fixture = new Fixture(mode)) {
                fixture.disable();
                require(fixture.place().isSuccessOrConsume(), mode + " supports an external placement while disabled");
                fixture.expectSelection(3, 3);
                require(fixture.place().isSuccessOrConsume(), mode + " supports another external placement without a retained spoof");
                int usedSlot = "None".equals(mode) ? 3 : 8;
                fixture.expectUses(usedSlot, usedSlot);
                fixture.expectSelection(3, 3);
                fixture.disable();
                if ("None".equals(mode)) fixture.expectSlots();
                else fixture.expectSlots(8, 3, 8, 3);
                require(fixture.observer.events == ("None".equals(mode) ? 0 : 4),
                        mode + " restores each external placement once even without its own listener");
            }
            try (Fixture fixture = new Fixture(mode)) {
                fixture.disable();
                fixture.blockFly.placementAllowed = false;
                require(fixture.place() == ActionResultType.FAIL,
                        mode + " refuses an unusable external placement after preparation");
                fixture.expectUses();
                fixture.expectSelection(3, 3);
                fixture.disable();
                if ("Switch".equals(mode) || "Spoof".equals(mode)) fixture.expectSlots(8, 3);
                else fixture.expectSlots();
            }
        }
    }

    private static void changingModesReleasesThePreviousSelection() throws Exception {
        try (Fixture fixture = new Fixture("Spoof")) {
            fixture.prepareRepeatedly();
            fixture.blockFly.setSetting("ItemSpoof", "None");
            fixture.prepareRepeatedly();
            fixture.expectSlots(8, 3);
            fixture.expectSelection(3, 3);
            fixture.blockFly.setSetting("ItemSpoof", "Switch");
            fixture.prepareRepeatedly();
            fixture.expectSelection(8, 8);
            fixture.blockFly.setSetting("ItemSpoof", "LiteSpoof");
            fixture.prepareRepeatedly();
            fixture.expectSlots(8, 3, 8, 3);
            fixture.expectSelection(3, 3);
            require(fixture.place().isSuccessOrConsume(), "the newly selected LiteSpoof mode remains usable");
            fixture.blockFly.releaseItemSpoof();
            fixture.expectSlots(8, 3, 8, 3, 8, 3);
            fixture.expectSelection(3, 3);
        }
    }

    private static void missingBlocksReleaseThePreparedSelection() throws Exception {
        for (String mode : List.of("Switch", "Spoof")) {
            try (Fixture fixture = new Fixture(mode)) {
                fixture.prepareRepeatedly();
                fixture.blockFly.validSlot = -1;
                fixture.prepareRepeatedly();
                fixture.blockFly.releaseItemSpoof();
                fixture.expectSlots(8, 3);
                fixture.expectSelection(3, 3);
            }
        }
    }

    private static int controllerSlot(PlayerController controller) throws Exception {
        Field field = PlayerController.class.getDeclaredField("currentPlayerItem");
        field.setAccessible(true);
        return field.getInt(controller);
    }

    private static void set(Class<?> owner, Object instance, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class Fixture implements AutoCloseable {
        private final Minecraft minecraft;
        private final PlayerInventory inventory;
        private final RecordingController controller;
        private final RecordingNetwork network;
        private final TestBlockFly blockFly;
        private final Relay relay;
        private final Observer observer = new Observer();

        private Fixture(String mode) throws Exception {
            Unsafe unsafe = unsafe();
            minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            set(Minecraft.class, null, "instance", minecraft);
            ClientPlayerEntity player = (ClientPlayerEntity) unsafe.allocateInstance(ClientPlayerEntity.class);
            inventory = new PlayerInventory(player);
            inventory.currentItem = 3;
            set(PlayerEntity.class, player, "inventory", inventory);
            network = new RecordingNetwork();
            network.serverSlot = 3;
            ClientPlayNetHandler connection = (ClientPlayNetHandler) unsafe.allocateInstance(ClientPlayNetHandler.class);
            set(ClientPlayNetHandler.class, connection, "netManager", network);
            set(ClientPlayerEntity.class, player, "connection", connection);
            minecraft.player = player;
            // Slot tests never inspect blocks; a non-null owner permits the production placement transaction.
            minecraft.world = (ClientWorld) unsafe.allocateInstance(ClientWorld.class);
            controller = (RecordingController) unsafe.allocateInstance(RecordingController.class);
            set(PlayerController.class, controller, "mc", minecraft);
            set(PlayerController.class, controller, "connection", connection);
            controller.network = network;
            controller.usedSlots = new ArrayList<>();
            controller.result = ActionResultType.SUCCESS;
            controller.setCurrentPlayerItem(3);
            minecraft.playerController = controller;
            Module.mc = minecraft;
            blockFly = new TestBlockFly();
            ((BooleanSetting) blockFly.getSettingMap().get("Show Block Amount")).setCurrentValue(false);
            ((BooleanSetting) blockFly.getSettingMap().get("NoSwing")).setCurrentValue(true);
            blockFly.setSetting("ItemSpoof", mode);
            blockFly.enabled = true;
            blockFly.resetItemSpoofState();
            relay = new Relay(blockFly);
            EventBus.register(relay);
            EventBus.register(observer);
        }

        private void prepareRepeatedly() {
            for (int tick = 0; tick < 4; tick++) blockFly.prepareItemSpoof();
        }

        private ActionResultType place() {
            BlockRayTraceResult hit = new BlockRayTraceResult(new Vector3d(0.5D, 64D, 0.5D),
                    Direction.UP, new BlockPos(0, 63, 0), false);
            return blockFly.placeBlockWithSpoof(Hand.MAIN_HAND, hit);
        }

        private EventSendPacket userSelect(int slot) {
            inventory.currentItem = slot;
            // Vanilla updates its cache before posting the outgoing selection event.
            controller.setCurrentPlayerItem(slot);
            network.sendPacket(new CHeldItemChangePacket(slot));
            return network.lastEvent;
        }

        private void stopListening() {
            EventBus.unregister(relay);
            blockFly.enabled = false;
        }

        private void disable() {
            stopListening();
            blockFly.finishItemSpoofOnDisable();
            blockFly.finishItemSpoofOnDisable();
        }

        private void expectSlots(Integer... slots) {
            require(network.slots.equals(List.of(slots)),
                    "wire slots: expected " + List.of(slots) + " but got " + network.slots);
        }

        private void expectUses(Integer... slots) {
            require(controller.usedSlots.equals(List.of(slots)) && network.useSlots.equals(List.of(slots)),
                    "placement must use the same selected local and server slots: expected " + List.of(slots)
                            + ", local " + controller.usedSlots + ", server " + network.useSlots);
        }

        private void expectSelection(int localSlot, int serverSlot) throws Exception {
            require(inventory.currentItem == localSlot, "local slot: expected " + localSlot + " but got " + inventory.currentItem);
            require(blockFly.serverSideHotbarSlot == serverSlot && network.serverSlot == serverSlot
                            && controllerSlot(controller) == serverSlot,
                    "module, controller and submitted server slot must agree on " + serverSlot);
        }

        private void expectExternalSelection(int localSlot, int serverSlot) throws Exception {
            require(inventory.currentItem == localSlot && network.serverSlot == serverSlot
                            && controllerSlot(controller) == serverSlot,
                    "external selection must reach vanilla and the submitted connection");
            require(blockFly.serverSideHotbarSlot == -1 || blockFly.serverSideHotbarSlot == serverSlot,
                    "an external selection may invalidate the module cache but cannot retain a stale known slot");
        }

        @Override
        public void close() {
            EventBus.unregister(relay);
            EventBus.unregister(observer);
        }
    }

    private static final class TestBlockFly extends BlockFly {
        private int validSlot = 8;
        private boolean placementAllowed = true;

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public void refillHotbar() {
            // Inventory movement and geometric placement checks are separate from slot transactions.
        }

        @Override
        public int getValidHotbarItemSlot() {
            return validSlot;
        }

        @Override
        public boolean canPlaceItem(Hand hand) {
            return validSlot >= 0;
        }

        @Override
        public boolean isPlacementUsable(Hand hand, BlockRayTraceResult hit) {
            return placementAllowed && validSlot >= 0;
        }
    }

    private static final class RecordingController extends PlayerController {
        private RecordingNetwork network;
        private List<Integer> usedSlots;
        private ActionResultType result;
        private boolean throwOnUse;

        private RecordingController() {
            super(null, null);
        }

        @Override
        public ActionResultType func_217292_a(ClientPlayerEntity player, ClientWorld world, Hand hand, BlockRayTraceResult hit) {
            // Exercise vanilla's real deduplication cache before the recorded use.
            syncCurrentPlayItem();
            usedSlots.add(player.inventory.currentItem);
            network.sendPacket(new CPlayerTryUseItemOnBlockPacket(hand, hit));
            if (throwOnUse) throw new IllegalStateException("placement failure");
            return result;
        }
    }

    private static final class RecordingNetwork extends NetworkManager {
        private final List<Integer> slots = new ArrayList<>();
        private final List<Integer> useSlots = new ArrayList<>();
        private final List<String> placementOrder = new ArrayList<>();
        private EventSendPacket lastEvent;
        private int serverSlot;
        private int animations;

        private RecordingNetwork() {
            super(PacketDirection.CLIENTBOUND);
        }

        @Override
        public void sendPacket(IPacket<?> packet) {
            EventSendPacket event = new EventSendPacket(packet);
            lastEvent = event;
            EventBus.call(event);
            if (!event.cancelled) sendNoEventPacket(packet);
        }

        @Override
        public void sendNoEventPacket(IPacket<?> packet) {
            if (packet instanceof CHeldItemChangePacket selection) {
                serverSlot = selection.getSlotId();
                slots.add(serverSlot);
                placementOrder.add("slot:" + serverSlot);
            } else if (packet instanceof CPlayerTryUseItemOnBlockPacket) {
                useSlots.add(serverSlot);
                placementOrder.add("use:" + serverSlot);
            } else if (packet instanceof CAnimateHandPacket) {
                animations++;
            } else {
                throw new AssertionError("unexpected packet: " + packet.getClass().getSimpleName());
            }
        }
    }

    private static final class Relay {
        private final BlockFly blockFly;

        private Relay(BlockFly blockFly) {
            this.blockFly = blockFly;
        }

        @EventTarget
        @LowerPriority
        public void onSend(EventSendPacket event) {
            blockFly.onSendPacket(event);
        }
    }

    private static final class Observer {
        private int events;
        private int cancelSlot = -1;

        @EventTarget
        @LowestPriority
        public void onSend(EventSendPacket event) {
            if (event.packet instanceof CHeldItemChangePacket packet) {
                events++;
                if (packet.getSlotId() == cancelSlot) event.cancelled = true;
            }
        }
    }
}
