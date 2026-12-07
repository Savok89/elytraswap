package com.elytraswap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.item.equipment.Equippable;

public class ElytraSwapClient implements ClientModInitializer {
	public static final String MOD_ID = "elytraswap";

	private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private enum SpearState {
		IDLE,
		CHARGING,
		RELEASED
	}

	private static KeyMapping armorSwapKey;
	private static KeyMapping spearSwapKey;

	private static SpearState spearState = SpearState.IDLE;
	private static int spearPreviousSlot = -1;
	private static int spearDelay;
	private static int spearWait;

	@Override
	public void onInitializeClient() {
		armorSwapKey = register("key.elytraswap.swap");
		spearSwapKey = register("key.elytraswap.spear");

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (armorSwapKey.consumeClick()) {
				swapArmor(client);
			}

			while (spearSwapKey.consumeClick()) {
				swapSpear(client);
			}

			tickSpear(client);
		});
	}

	private static KeyMapping register(String translationKey) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(
				translationKey,
				InputConstants.Type.KEYBOARD,
				InputConstants.UNKNOWN.getValue(),
				KeyMapping.Category.GAMEPLAY
		));
	}

	private static void swapArmor(Minecraft mc) {
		LocalPlayer player = mc.player;

		if (player == null || mc.gameMode == null || mc.level == null) {
			return;
		}

		InventoryMenu menu = player.inventoryMenu;

		if (!menu.getCarried().isEmpty()) {
			return;
		}

		ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
		ItemStack source = isElytra(chest)
				? findInInventory(menu, ElytraSwapClient::isChestplate)
				: findInInventory(menu, ElytraSwapClient::isElytra);

		if (source == null) {
			return;
		}

		int sourceSlot = indexOf(menu, source);
		int armorSlot = findArmorSlot(menu, source);

		if (sourceSlot < 0 || armorSlot < 0) {
			return;
		}

		if (chest.isEmpty()) {
			click(mc, player, menu, sourceSlot);
			click(mc, player, menu, armorSlot);
			return;
		}

		click(mc, player, menu, armorSlot);
		click(mc, player, menu, sourceSlot);
		click(mc, player, menu, armorSlot);
	}

	static void swapSpear(Minecraft mc) {
		LocalPlayer player = mc.player;

		if (player == null || mc.gameMode == null || player.connection == null) {
			return;
		}

		if (spearState != SpearState.IDLE) {
			return;
		}

		if (isSpear(player.getMainHandItem())) {
			spearPreviousSlot = -1;
		} else {
			int target = findSpearSlot(player);

			if (target < 0) {
				LOGGER.info("[elytraswap] no spear in hotbar");
				return;
			}

			spearPreviousSlot = player.getInventory().getSelectedSlot();
			selectSlot(player, target);
		}

		spearState = SpearState.CHARGING;
		spearDelay = 1;
		spearWait = 0;
	}

	private static void tickSpear(Minecraft mc) {
		if (spearState == SpearState.IDLE) {
			return;
		}

		LocalPlayer player = mc.player;

		if (player == null || mc.gameMode == null) {
			spearState = SpearState.IDLE;
			spearPreviousSlot = -1;
			return;
		}

		if (spearDelay > 0) {
			spearDelay--;
			return;
		}

		if (spearState == SpearState.CHARGING) {
			ItemStack stack = player.getMainHandItem();

			if (!player.cannotAttackWithItem(stack, 0)) {
				jab(mc, player);
				spearState = SpearState.RELEASED;
				spearDelay = 1;
				return;
			}

			if (++spearWait > 60) {
				LOGGER.info("[elytraswap] attack charge not ready, giving up");
				spearState = SpearState.RELEASED;
				spearDelay = 1;
			}

			return;
		}

		if (spearPreviousSlot >= 0) {
			selectSlot(player, spearPreviousSlot);
		}

		spearState = SpearState.IDLE;
		spearPreviousSlot = -1;
	}

	private static void jab(Minecraft mc, LocalPlayer player) {
		ItemStack stack = player.getMainHandItem();
		PiercingWeapon weapon = stack.get(DataComponents.PIERCING_WEAPON);

		if (weapon == null) {
			LOGGER.info("[elytraswap] held item is not a piercing weapon: {}", stack.getItem());
			return;
		}

		mc.gameMode.piercingAttack(stack.getAttackAnimation(), weapon);
		LOGGER.info("[elytraswap] jab with {}", stack.getItem());
	}

	private static int findSpearSlot(LocalPlayer player) {
		for (int i = 0; i < Inventory.getSelectionSize(); i++) {
			if (isSpear(player.getInventory().getItem(i))) {
				return i;
			}
		}

		return -1;
	}

	private static void selectSlot(LocalPlayer player, int slot) {
		player.getInventory().setSelectedSlot(slot);
		player.connection.send(new ServerboundSetCarriedItemPacket(slot));
	}

	private static void click(Minecraft mc, LocalPlayer player, InventoryMenu menu, int slot) {
		mc.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.PICKUP, player);
	}

	private static ItemStack findInInventory(InventoryMenu menu, java.util.function.Predicate<ItemStack> predicate) {
		for (int i = InventoryMenu.INV_SLOT_START; i <= InventoryMenu.SHIELD_SLOT; i++) {
			ItemStack stack = menu.getSlot(i).getItem();

			if (predicate.test(stack)) {
				return stack;
			}
		}

		return null;
	}

	private static int indexOf(InventoryMenu menu, ItemStack target) {
		for (int i = InventoryMenu.INV_SLOT_START; i <= InventoryMenu.SHIELD_SLOT; i++) {
			if (menu.getSlot(i).getItem() == target) {
				return i;
			}
		}

		return -1;
	}

	private static int findArmorSlot(InventoryMenu menu, ItemStack toPlace) {
		for (int i = InventoryMenu.ARMOR_SLOT_START; i < InventoryMenu.ARMOR_SLOT_END; i++) {
			Slot slot = menu.getSlot(i);

			if (slot.mayPlace(toPlace)) {
				return i;
			}
		}

		return -1;
	}

	private static boolean isSpear(ItemStack stack) {
		return !stack.isEmpty() && stack.getItem().builtInRegistryHolder().is(ItemTags.SPEARS);
	}

	private static boolean isElytra(ItemStack stack) {
		return !stack.isEmpty() && stack.has(DataComponents.GLIDER);
	}

	private static boolean isChestplate(ItemStack stack) {
		if (stack.isEmpty() || isElytra(stack)) {
			return false;
		}

		Equippable equippable = stack.get(DataComponents.EQUIPPABLE);

		return equippable != null && equippable.slot() == EquipmentSlot.CHEST;
	}
}
