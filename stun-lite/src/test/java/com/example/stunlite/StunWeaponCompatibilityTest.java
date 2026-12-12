package com.example.stunlite;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StunWeaponCompatibilityTest {
    private static HolderLookup.RegistryLookup<Enchantment> enchantments;

    @BeforeAll
    static void bootstrapVanillaItemsAndEnchantments() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // Use Mojang's actual built-in enchantment definitions, not handcrafted
        // test effects: ItemStack.forEachModifier must include their attributes.
        HolderLookup.Provider registries = VanillaRegistries.createLookup();
        // In 26.1.2 registry components are bound separately from Bootstrap.
        // Apply the real vanilla item defaults before constructing ItemStacks.
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)
                .forEach(components -> components.apply());
        enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
    }

    @Test
    void ordinaryUnenchantedCombatItemsRemainSafe() {
        assertTrue(StunEligibility.safeToSwap(new ItemStack(Items.DIAMOND_SWORD)));
        assertTrue(StunEligibility.safeToSwap(new ItemStack(Items.DIAMOND_AXE)));
        assertTrue(StunEligibility.safeToSwap(new ItemStack(Items.MACE)));
    }

    @Test
    void vanillaShieldIsNearActivationOnUseTicksThreeAndFour() {
        ItemStack shield = new ItemStack(Items.SHIELD);
        assertFalse(StunEligibility.inLateShieldRaise(shield, 0));
        assertFalse(StunEligibility.inLateShieldRaise(shield, 2));
        assertTrue(StunEligibility.inLateShieldRaise(shield, 3));
        assertTrue(StunEligibility.inLateShieldRaise(shield, 4));
        assertFalse(StunEligibility.inLateShieldRaise(shield, 5));
        assertFalse(StunEligibility.inLateShieldRaise(shield, 6));
    }

    @Test
    void oneTickShieldUsesItsOwnDelayAndRequiresUseToHaveStarted() {
        ItemStack shield = new ItemStack(Items.SHIELD);
        BlocksAttacks vanilla = shield.get(DataComponents.BLOCKS_ATTACKS);
        shield.set(DataComponents.BLOCKS_ATTACKS, new BlocksAttacks(0.05F,
                vanilla.disableCooldownScale(), vanilla.damageReductions(), vanilla.itemDamage(),
                vanilla.bypassedBy(), vanilla.blockSound(), vanilla.disableSound()));
        assertFalse(StunEligibility.inLateShieldRaise(shield, -1));
        assertTrue(StunEligibility.inLateShieldRaise(shield, 0));
        assertFalse(StunEligibility.inLateShieldRaise(shield, 1));
    }

    @Test
    void lateRaiseRequiresBothTheShieldItemAndItsBlockingComponent() {
        ItemStack shield = new ItemStack(Items.SHIELD);
        ItemStack stick = new ItemStack(Items.STICK);
        stick.set(DataComponents.BLOCKS_ATTACKS, shield.get(DataComponents.BLOCKS_ATTACKS));
        shield.remove(DataComponents.BLOCKS_ATTACKS);
        assertFalse(StunEligibility.inLateShieldRaise(stick, 4));
        assertFalse(StunEligibility.inLateShieldRaise(shield, 4));
        assertFalse(StunEligibility.inLateShieldRaise(ItemStack.EMPTY, 4));
    }

    @Test
    void ordinarySwordAndMaceKeepTheEarlyOpportunityWithAnAxeHeld() {
        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        assertTrue(StunEligibility.canCheckBeforeRestore(new ItemStack(Items.DIAMOND_SWORD), axe));
        assertTrue(StunEligibility.canCheckBeforeRestore(new ItemStack(Items.MACE), axe));
    }

    @Test
    void minimumChargeWeaponUsesItsRestoredContextRatherThanTheAxesSpeed() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        for (float minimum : new float[]{0.001F, 0.5F, 1.0F, Float.NaN,
                Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            sword.set(DataComponents.MINIMUM_ATTACK_CHARGE, minimum);
            assertFalse(StunEligibility.canCheckBeforeRestore(sword, axe));
        }
        for (float minimum : new float[]{0.0F, -0.0F, -1.0F}) {
            sword.set(DataComponents.MINIMUM_ATTACK_CHARGE, minimum);
            assertTrue(StunEligibility.canCheckBeforeRestore(sword, axe));
        }
    }

    @Test
    void earlyPickRequiresTheWholeRangeComponentNotOnlyMaximumReach() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        AttackRange base = new AttackRange(0, 3, 0, 5, 0.1F, 1);
        sword.set(DataComponents.ATTACK_RANGE, base);
        for (AttackRange different : new AttackRange[]{
                new AttackRange(1, 3, 0, 5, 0.1F, 1),
                new AttackRange(0, 2, 0, 5, 0.1F, 1),
                new AttackRange(0, 3, 1, 5, 0.1F, 1),
                new AttackRange(0, 3, 0, 4, 0.1F, 1),
                new AttackRange(0, 3, 0, 5, 0.2F, 1),
                new AttackRange(0, 3, 0, 5, 0.1F, 2)}) {
            axe.set(DataComponents.ATTACK_RANGE, different);
            assertFalse(StunEligibility.canCheckBeforeRestore(sword, axe));
        }
        axe.set(DataComponents.ATTACK_RANGE, new AttackRange(0, 3, 0, 5, 0.1F, 1));
        assertTrue(StunEligibility.canCheckBeforeRestore(sword, axe));
        axe.remove(DataComponents.ATTACK_RANGE);
        assertFalse(StunEligibility.canCheckBeforeRestore(sword, axe));
        sword.remove(DataComponents.ATTACK_RANGE);
        assertTrue(StunEligibility.canCheckBeforeRestore(sword, axe));
    }

    @Test
    void earlyCompatibilityReadsTheLiveStackWithoutModifyingEitherWeapon() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        ItemStack swordBefore = sword.copy();
        ItemStack axeBefore = axe.copy();
        assertTrue(StunEligibility.canCheckBeforeRestore(sword, axe));
        assertTrue(ItemStack.isSameItemSameComponents(swordBefore, sword));
        assertTrue(ItemStack.isSameItemSameComponents(axeBefore, axe));
        sword.set(DataComponents.MINIMUM_ATTACK_CHARGE, 1.0F);
        assertFalse(StunEligibility.canCheckBeforeRestore(sword, axe));
        sword.remove(DataComponents.MINIMUM_ATTACK_CHARGE);
        assertTrue(StunEligibility.canCheckBeforeRestore(sword, axe));
    }

    @Test
    void sweepingEdgeSwordDoesNotBlockTheInitialAxeSwap() {
        ItemStack sword = enchanted(Items.DIAMOND_SWORD, Enchantments.SWEEPING_EDGE, 3);
        assertTrue(mainHandAttributes(sword).contains(Attributes.SWEEPING_DAMAGE_RATIO),
                "Vanilla Sweeping Edge contributes its effect through ItemStack.forEachModifier.");
        assertTrue(StunEligibility.safeToSwap(sword),
                "A normal Sweeping Edge sword must not be rejected as a movement-changing item.");
    }

    @Test
    void efficiencyAxeRemainsEligibleForTheDisableSwap() {
        ItemStack axe = enchanted(Items.DIAMOND_AXE, Enchantments.EFFICIENCY, 5);
        assertTrue(mainHandAttributes(axe).contains(Attributes.MINING_EFFICIENCY),
                "Vanilla Efficiency contributes its effect through ItemStack.forEachModifier.");
        assertTrue(StunEligibility.safeToSwap(axe),
                "A normal Efficiency axe must not be skipped by the hotbar scan.");
    }

    @Test
    void typicalFullyEnchantedSwordAndAxeRemainSafe() {
        ItemStack sword = enchanted(Items.NETHERITE_SWORD, Enchantments.SWEEPING_EDGE, 3);
        sword.enchant(enchantments.getOrThrow(Enchantments.SHARPNESS), 5);
        sword.enchant(enchantments.getOrThrow(Enchantments.UNBREAKING), 3);
        sword.enchant(enchantments.getOrThrow(Enchantments.MENDING), 1);
        ItemStack axe = enchanted(Items.NETHERITE_AXE, Enchantments.EFFICIENCY, 5);
        axe.enchant(enchantments.getOrThrow(Enchantments.SHARPNESS), 5);
        axe.enchant(enchantments.getOrThrow(Enchantments.UNBREAKING), 3);
        axe.enchant(enchantments.getOrThrow(Enchantments.MENDING), 1);
        assertTrue(StunEligibility.safeToSwap(sword));
        assertTrue(StunEligibility.safeToSwap(axe));
    }

    @Test
    void movementSpeedModifierStillPreventsUnsafeMidTickSwaps() {
        ItemStack sword = enchanted(Items.DIAMOND_SWORD, Enchantments.SWEEPING_EDGE, 3);
        addModifier(sword, Attributes.MOVEMENT_SPEED, EquipmentSlotGroup.MAINHAND);
        assertFalse(StunEligibility.safeToSwap(sword));
    }

    @Test
    void gravityModifierStillPreventsUnsafeMidTickSwaps() {
        ItemStack axe = enchanted(Items.DIAMOND_AXE, Enchantments.EFFICIENCY, 5);
        addModifier(axe, Attributes.GRAVITY, EquipmentSlotGroup.MAINHAND);
        assertFalse(StunEligibility.safeToSwap(axe));
    }

    @Test
    void entityReachModifierStillPreventsUnsafeMidTickSwaps() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        addModifier(sword, Attributes.ENTITY_INTERACTION_RANGE, EquipmentSlotGroup.MAINHAND);
        assertFalse(StunEligibility.safeToSwap(sword));
    }

    @Test
    void offhandOnlyMovementModifierDoesNotAffectTheMainHandSwap() {
        ItemStack axe = enchanted(Items.DIAMOND_AXE, Enchantments.EFFICIENCY, 5);
        addModifier(axe, Attributes.MOVEMENT_SPEED, EquipmentSlotGroup.OFFHAND);
        assertFalse(mainHandAttributes(axe).contains(Attributes.MOVEMENT_SPEED));
        assertTrue(StunEligibility.safeToSwap(axe));
    }

    @Test
    void emptyStackIsNeverASafeSwapTarget() {
        assertFalse(StunEligibility.safeToSwap(ItemStack.EMPTY));
    }

    private static ItemStack enchanted(Item item, ResourceKey<Enchantment> enchantment, int level) {
        ItemStack stack = new ItemStack(item);
        stack.enchant(enchantments.getOrThrow(enchantment), level);
        assertTrue(stack.isEnchanted());
        return stack;
    }

    private static Set<Holder<Attribute>> mainHandAttributes(ItemStack stack) {
        Set<Holder<Attribute>> attributes = new HashSet<>();
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> attributes.add(attribute));
        return attributes;
    }

    private static void addModifier(ItemStack stack, Holder<Attribute> attribute, EquipmentSlotGroup slot) {
        ItemAttributeModifiers existing = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, existing.withModifierAdded(attribute,
                new AttributeModifier(Identifier.fromNamespaceAndPath("stun-lite-test", "unsafe-swap"),
                        0.25D, AttributeModifier.Operation.ADD_VALUE), slot));
    }
}
