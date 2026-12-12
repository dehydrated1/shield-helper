package com.example.stunlite;

import java.util.Objects;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Weapon, shield and reach checks for a manual stun attempt. */
final class StunEligibility {
    private static final int SHIELD_RAISE_LEAD_TICKS = 2;

    private StunEligibility() {
    }

    static boolean startingWeapon(ItemStack stack) {
        return (stack.is(ItemTags.SWORDS) || stack.getItem() instanceof MaceItem)
                && safeToSwap(stack);
    }

    static boolean canCheckBeforeRestore(ItemStack original, ItemStack held) {
        // A charge-gated weapon needs its restored attack-speed context. Likewise,
        // differing range components can change vanilla's nearest-entity pick.
        // Keep those cases on the ordinary after-input path, not a guessed check.
        float minimumCharge = original.getOrDefault(DataComponents.MINIMUM_ATTACK_CHARGE, 0.0F);
        return Float.isFinite(minimumCharge) && minimumCharge <= 0.0F
                && Objects.equals(original.get(DataComponents.ATTACK_RANGE), held.get(DataComponents.ATTACK_RANGE));
    }

    static boolean safeToSwap(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        boolean[] safe = {true};
        try {
            stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                // Swapping movement/gravity/range modifiers partway through a
                // tick would require prediction machinery this mod does not own.
                // forEachModifier also includes enchantments: Sweeping Edge
                // and Efficiency change combat/mining, not movement or reach.
                if (!attribute.equals(Attributes.ATTACK_DAMAGE)
                        && !attribute.equals(Attributes.ATTACK_SPEED)
                        && !attribute.equals(Attributes.ATTACK_KNOCKBACK)
                        && !attribute.equals(Attributes.SWEEPING_DAMAGE_RATIO)
                        && !attribute.equals(Attributes.MINING_EFFICIENCY)) {
                    safe[0] = false;
                }
            });
        } catch (RuntimeException ignored) {
            return false;
        }
        return safe[0];
    }

    static boolean targetAllowed(LocalPlayer player, Player target) {
        return target != player && target.level() == player.level()
                && target.isAlive() && !target.isRemoved() && target.isAttackable()
                && !target.isSpectator() && !target.isCreative()
                && !target.isInvulnerable() && !target.getAbilities().invulnerable
                && player.canHarmPlayer(target);
    }

    static boolean canDisable(LocalPlayer player, Player target, ItemStack axe) {
        if (!targetAllowed(player, target) || !axe.is(ItemTags.AXES) || !safeToSwap(axe)) {
            return false;
        }
        ItemStack shield = target.getItemBlockingWith();
        if (shield == null) {
            if (!target.isUsingItem()) {
                return false;
            }
            shield = target.getUseItem();
            if (!inLateShieldRaise(shield, target.getTicksUsingItem())) {
                return false;
            }
        }
        Weapon weapon = axe.get(DataComponents.WEAPON);
        BlocksAttacks blocking = shield.get(DataComponents.BLOCKS_ATTACKS);
        if (!shield.is(Items.SHIELD) || weapon == null || blocking == null
                || !producesCooldown(weapon.disableBlockingForSeconds(), blocking.disableCooldownScale())) {
            return false;
        }
        double angle = shieldAngle(player.position(), target.position(), target.getYHeadRot());
        if (!Double.isFinite(angle)) {
            return false;
        }
        try {
            var source = axe.getDamageSource(player, () -> player.damageSources().playerAttack(player));
            if (source.is(DamageTypeTags.IS_PROJECTILE)
                    || blocking.bypassedBy().map(types -> types.contains(source.typeHolder())).orElse(false)) {
                return false;
            }
            float blocked = blocking.resolveBlockedDamage(source, 1.0F, angle);
            return Float.isFinite(blocked) && blocked > 0.0F;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static boolean inLateShieldRaise(ItemStack shield, int useTicks) {
        if (!shield.is(Items.SHIELD) || useTicks < 0) {
            return false;
        }
        BlocksAttacks blocking = shield.get(DataComponents.BLOCKS_ATTACKS);
        if (blocking == null) {
            return false;
        }
        int delay = blocking.blockDelayTicks();
        return useTicks < delay && delay - useTicks <= SHIELD_RAISE_LEAD_TICKS;
    }

    static double reach(LocalPlayer player, ItemStack firstWeapon, ItemStack secondWeapon) {
        AttackRange first = firstWeapon.get(DataComponents.ATTACK_RANGE);
        AttackRange second = secondWeapon.get(DataComponents.ATTACK_RANGE);
        return cappedReach(player.entityInteractionRange(),
                first == null ? Double.NaN : first.maxReach(),
                second == null ? Double.NaN : second.maxReach());
    }

    static double cappedReach(double playerReach, double firstReach, double secondReach) {
        if (!Double.isFinite(playerReach)) {
            return 0.0D;
        }
        double reach = playerReach;
        if (Double.isFinite(firstReach)) {
            reach = Math.min(reach, firstReach);
        }
        if (Double.isFinite(secondReach)) {
            reach = Math.min(reach, secondReach);
        }
        return Math.max(0.0D, reach - 0.05D);
    }

    static boolean clearRay(LocalPlayer player, Player target, Vec3 eye, float yaw, float pitch,
                            double reach) {
        if (eye == null || !Double.isFinite(reach) || reach <= 0.0D
                || !Double.isFinite(eye.x) || !Double.isFinite(eye.y) || !Double.isFinite(eye.z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            return false;
        }
        Vec3 end = eye.add(Vec3.directionFromRotation(pitch, yaw).scale(reach));
        var box = target.getBoundingBox();
        Vec3 entityHit = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
        if (entityHit == null) {
            return false;
        }
        try {
            var blockHit = player.level().clip(new ClipContext(
                    eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            return blockHit.getType() == HitResult.Type.MISS
                    || blockHit.getType() == HitResult.Type.BLOCK
                    && eye.distanceToSqr(entityHit) < eye.distanceToSqr(blockHit.getLocation());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static boolean producesCooldown(float seconds, float scale) {
        float ticks = seconds * scale * 20.0F;
        return Float.isFinite(seconds) && Float.isFinite(scale)
                && seconds > 0.0F && scale > 0.0F && Float.isFinite(ticks) && Math.round(ticks) > 0;
    }

    static double shieldAngle(Vec3 attacker, Vec3 target, float headYaw) {
        double dx = attacker.x - target.x;
        double dz = attacker.z - target.z;
        double length = Math.hypot(dx, dz);
        if (!Double.isFinite(length) || length <= 1.0E-6D || !Float.isFinite(headYaw)) {
            return Double.NaN;
        }
        Vec3 facing = Vec3.directionFromRotation(0.0F, headYaw);
        return Math.acos(Math.clamp((dx * facing.x + dz * facing.z) / length, -1.0D, 1.0D));
    }
}
