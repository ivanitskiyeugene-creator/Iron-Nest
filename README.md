# The Iron Nested (`ironnest_addon`)

Addon for Minecraft 1.21.1 / NeoForge 21.1.x built against **Create 6.0.10**,
**Sable 2.0.3**, **Create Big Cannons 5.11.7** and optionally **Let it Walk! 1.0.0**.

## Features

### 1. Creative Motor: 0.5 RPM minimum
Create's Creative Motor stores its speed as an integer number of RPM with a hard
1 RPM floor. Three Mixin classes re-scale the motor's `ScrollValueBehaviour` to
**half-RPM units** (`[-512, 512]` = `-256..256` RPM, default `32` = 16 RPM):

* `CreativeMotorBlockEntityMixin` — expands the range and scales
  `getGeneratedSpeed()` by `0.5f`;
* `KineticScrollValueBehaviourMixin` — half-RPM value board (`maxValue = 512`),
  `Math.max(1, ...)` floor becomes **0.5 RPM**, fractional formatting;
* `ValueSettingsScreenMixin` — Shift **or** Ctrl gives a fine **0.5 RPM** step
  (1 half-unit), normal scrolling steps by 1 RPM (2 half-units).

### 2. `cable_anchor` — Sable-aware power cable bundles
* Right-click one anchor, then right-click another anchor **in the same Sable
  sub-level** (or both in the ordinary world, max. 48 blocks apart) to string a
  power cable.
* Right-click an already linked anchor to add cores to the bundle, up to **5**
  (`count` 1–5); sneak + right-click reduces the count.
* The link is persisted in NBT (link id, partner position, sub-level id, core
  count) and synced to clients via `getUpdateTag` / `getUpdatePacket`.
* **One shared Verlet chain per bundle** (`CableBundlePhysics`) computes sag and
  inertia for the whole bundle, including acceleration of a moving Sable
  sub-level (anchor positions are transformed through `ClientSubLevel.renderPose`).
* `CableRenderer` (`RenderLevelStageEvent.Stage.AFTER_LEVEL`) draws each of the
  up to 5 cores with individual attachment, length, sag and phase offsets for a
  natural, slightly desynchronised bundle.

### 3. `mantlet_riveter` — physical gun mantlet
* Hold the **Mantlet Riveter** («Клепальщик кожуха») and right-click **6 points**
  along the turret embrasure contour, then **6 matching points** on the gun
  barrel. Each click stores the **exact fractional local `Vec3`**, face normal,
  bevel angle and the owning **Sable sub-level UUID**, so the mounting survives
  sub-level movement and reassembly.
* 45° bevels (Copycats+ / FramedBlocks) are detected from the clicked face
  normal; each of the 12 points gets a riveted 3D flange collar flush with the
  surface tilt (0° or ±45°). **Alt + Mouse Wheel** adjusts the bevel manually in
  45° steps.
* While holding the tool, a **holographic preview** highlights the set points
  `1..6` and draws guide lines toward the sight.
* **Shift + Mouse Wheel** over a mounted mantlet changes slack in `1.0..2.5`.
* Right-click a mounted mantlet with **any vanilla dye** to paint it (default
  dark rubberized canvas `0x2A2C2E`); right-click with a **sponge** (or
  water/milk bucket) to wash the paint off; **sneak + right-click** with the
  riveter removes the mantlet.
* `MantletPhysics` simulates **6 strands × 10 Verlet nodes** on the client with
  gravity sag, inertia from turret/barrel steps and elevation, and a push-out
  constraint against the barrel cylinder — no Sable/Rapier collision queries.
* `MantletRenderer` (`RenderLevelStageEvent.Stage.AFTER_LEVEL`) draws a
  procedural 3D conical canvas sleeve with large longitudinal folds using the
  dense industrial canvas texture
  (`assets/ironnest_addon/textures/entity/gun_mantlet.png`, also mirrored at
  `assets/the_iron_nested/textures/entity/gun_mantlet.png`), with smooth
  `partialTick` pose interpolation.

## Building

```bash
./gradlew build
```

The mod jars in `libs/` are wired as `compileOnly` dependencies in `build.gradle`
and declared in `META-INF/neoforge.mods.toml` (`sable`, `create`,
`createbigcannons` required; `let_it_walk` optional).
