# Stun Lite

A separate, minimal client-only mod for Minecraft 26.1.2, Fabric Loader 0.19.3+
and Java 25. Fabric API and Mod Menu are not required.

## Behavior

With a sword or mace selected and an axe in your hotbar, click a player who is
raising a shield toward you or already blocking. Stun Lite swings the axe on
that click if the shield is active or within two ticks of activation. A standard
shield takes five ticks to activate, so the axe is eligible after three ticks
of observed use. An earlier click swings your selected weapon. If the axe hit
reaches the server before the shield activates, it can deal ordinary axe damage.

Stun Lite can attempt one follow-up after restoring your original weapon on a following
client tick, before movement. Its configurable target is 0–50 ms
after the first hit. A follow-up is eligible through 100 ms. Your crosshair must still
select that player. A missed follow-up window is skipped, not replayed later;
the weapon still restores. A slow tick can cause that extra hit to be skipped.
When no manual action is queued, Lite checks at the start of the next tick,
before the usual input-processing work can use up the remaining time. Otherwise,
it leaves vanilla input handling first and checks afterward. Walking and sprinting
do not block the early check; queued clicks, item use, hotbar and menu actions do.
The early check first validates aim without swapping or consuming the pending
hit. A failed check leaves the usual after-input opportunity available in that
same tick. Custom weapons with minimum
charge requirements or different range components use the normal after-input
path so the check sees the restored weapon's actual context.

Reach, line of sight, and shield facing are checked on the original click.
New clicks cancel the extra hit and interrupt an optional axe hold; manually
scrolling to another hotbar slot takes priority over automatic restoration.
Normal combat and mining enchantments,
including Sweeping Edge swords and Efficiency axes, are supported. Custom
movement-changing weapons are left to vanilla rather than requiring prediction code.

There is no silent aim, rotation control, web placement, sneak automation,
high-ping mode, or target scanning.

## Settings

With Mod Menu installed, open **Mods > Stun Lite > Configure**. Without Mod Menu,
bind **Open Stun Lite Settings** under **Controls > Key Binds > Gameplay**; it is
unbound by default to avoid conflicts. The screen has enable, stun double-click,
status message, temporary hit-debug, and timing controls, plus a Keybinds button.
There is no reset button.

With stun double-click **ON**, the slider is **2nd Hit Target**, adjustable from
**0–50 ms** in 1 ms steps. The default **0 ms** means the earliest eligible check
after the first tick ends. This target sets the minimum wait for the swap back
and extra hit. If the early check precedes the target, Lite checks again after
input in the same tick. If both checks are too early, Lite checks the following
tick. For example, a **50 ms** target allows a follow-up from **50 through
100 ms** after the axe hit. If a slow tick carries the next check past 100 ms,
Lite restores the original weapon and skips the extra hit.

With stun double-click **OFF**, that row becomes **Swap-back Delay**. Its default
is **Fastest (next tick)**, stored as 0 for compatibility. Both 0 and 1 restore in
the next input phase; 2–4 hold the actual axe until the corresponding following
tick (roughly 100–200 ms at normal tick speed). There is no extra hit in this mode.
Both timing choices are saved separately and retained when switching modes.

The first axe attack is never delayed. Restoration never runs after movement or
at tick-end, including cancellation cleanup. Tick lag or catch-up can change
elapsed time. The target is captured per click; changes apply to the next click.
Disabling double-click cancels an outstanding extra hit.

A fresh attack, use, pick input, or held mining interrupts an already waiting
hold, restores the original slot if Lite still owns it, and proceeds normally. Turning Lite off
also restores first, before yielding control to Shield Helper. Manual slot changes
always win. Opening a menu cancels optional follow-up work.

Settings are saved in the profile's `config/stun-lite.json`. GUI changes apply
without a restart; keybinds continue to use vanilla's options file.

## Temporary hit diagnostics

Hit Debug is off by default and saves independently of the status-message
toggle. It records local attack decisions, including clicks that never start
a stun sequence. Enabling it does **not** enable Stun Lite itself.

For a short test instead of another whole fight:

1. Turn **Stun Lite ON** and **Hit Debug ON**, then close the settings screen.
2. Look for the top-left **SL D5** panel before fighting. Close menus and make
   sure F1 has not hidden the HUD. It renders independently of logging, tick
   progress, and whether Lite is enabled. The `H/R` tick counters should advance;
   inputs and starts advance only when their respective paths run with debug on.
   The settings footer also shows `SL D5` and counters, independently of the HUD
   hook. Screenshot this footer if the panel is missing. Counters are per launch,
   not per fight; a paused menu can stop ticks normally.
3. With a sword or mace selected and an axe in the hotbar, aim at a nearby
   player facing you with their shield raised. Click once, without another
   click or slot change during the follow-up. Repeat only a few times if needed.
4. Screenshot the panel after the attempt, then turn **Hit Debug OFF**. The last
   follow-up stays visible across later unrelated clicks. Also inspect the four
   diagnostic prefixes below in the profile's `logs/latest.log`, if present.

The panel's `Log INFO` field reports what the logging backend advertises, not
proof that a line reached the log file. `?` means it has not been observed yet.
Error counters name a fixed diagnostic site, never exception text or player data.
`--` means a delay or charge has not been sampled. Rendering and log output still
have overhead; leave Hit Debug off outside short tests. Debug is off by default.

- `[Stun Lite debug]`: runtime enable/readiness and diagnostic-setting state.
- `[Stun Lite input]`: entry to vanilla's attack-start method, with the
  crosshair hit type (`ENTITY`, `BLOCK`, `MISS`, or `NONE`). This is not proof
  that an entity attack was dispatched.
- `[Stun Lite start]`: the first eligibility failure, or acceptance, when the
  entity-attack path reaches Lite. An input marker without a corresponding
  start marker can mean vanilla or another mod stopped before that path;
  block/air clicks do not take it. It does not identify a particular mod as
  the cause. A rejected start reports the first failed gate, not every possible
  reason the attempt could fail.
- `[Stun Lite follow-up]`: whether the second attack call completed or was
  skipped, elapsed milliseconds, and client attack charge.

`ATTACK_CALL_RETURNED` is **not confirmation of server damage**; follow-up
samples report `server_damage=unknown`. The dispatch sample uses the timestamp
of the final deadline check, not the later log-writing time. Charge is the
client's pre-attack estimate after restoring your original weapon; it is
`unavailable` for skips before that point. Cancellation/error samples record
the time their outcome was recorded, not an attack time. The diagnostic entries
do not record player names, server addresses, or chat.

These diagnostics cannot reveal a server's exact rejection reason. They do not
change the configured target, extend the 100 ms limit, retry attacks, or send
extra packets. Only 16 entries are buffered; older ones are dropped on overflow.
Formatting and log writing run at the end of the client tick, only with no
pending follow-up, at most four entries plus an overflow notice per flush.
Consequently, missing entries after an overflow are not evidence that a path
never ran. Logging still has overhead, so keep it off outside a short test.

## Toggle

Press **J** to turn Stun Lite on or off. Rebind **Toggle Stun Lite** under
Minecraft's **Controls → Key Binds → Gameplay**; vanilla saves the binding in
its options. The action bar shows the current state. Key presses in menus are
discarded, not applied later.

Stun Lite starts on when installed alone, or off when Shield Helper is also
installed until you explicitly choose an enabled state. That choice is saved
across restarts along with the other settings.

## Build

From the repository root:

```powershell
.\gradlew.bat :stun-lite:build --no-daemon
```

Install `stun-lite/build/libs/stun-lite-1.0.0.jar`, not the sources jar, into a
Minecraft 26.1.2 Fabric profile.

## Alongside Shield Helper

Both jars may be installed in the same profile, but only one handles attacks.
Use the updated Shield Helper jar from this build alongside Stun Lite. Turning
Lite on temporarily pauses Shield Helper automation without changing or saving
its settings. Turning Lite off releases that pause; Shield Helper follows its
existing enabled setting and normal toggle key (V by default).

If Shield Helper has an action in progress, it first cancels optional work and
finishes safe restoration. Lite does not queue attacks while waiting for that
handoff. Turning Lite off also restores any weapon slot it still owns before
releasing the full mod.

Older Shield Helper builds lacking the compatibility handshake can still load
alongside this jar, but Lite stays off and asks for an update if toggled. The
handshake uses Fabric Loader's optional `stun-lite:attack-owner-v1` entrypoint
and JDK `Predicate<Boolean>`; neither jar has a class dependency on the other.
No additional API library is bundled or required by Lite.

Building does not install either jar or overwrite your current profile/settings.
