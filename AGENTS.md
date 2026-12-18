# GuizhanLibPlugin

Paper/Spigot library plugin for Simplified-Chinese Slimefun addon development: bundles the
GuizhanLib library and provides the universal auto-updater. Published to Maven Central as a
shaded jar (dependencies relocated to `net.guizhanss.minecraft.guizhanlib.libs.*`).

## Commands

Use the Gradle wrapper; any JDK 21+ works. Gradle reports `UP-TO-DATE` without running —
always pass `--no-build-cache --rerun-tasks` so a green result means the task really ran.

| Task | Command |
|---|---|
| Full check before finishing | `./gradlew --no-build-cache --rerun-tasks spotlessCheck test build` |
| Javadoc lint | same as above with `javadoc` appended (zero new warnings in `updater.universal` and `config`) |
| Format code | `./gradlew spotlessApply` (run after edits; also satisfies the check) |

CI runs `./gradlew clean spotlessCheck build` on JDK 21; `build` depends on `shadowJar`, so `build` always
produces the shaded artifact. `runServer` boots a live Paper server — manual testing only,
never a verification step.

## Conventions

- Formatting is enforced by Spotless (see build.gradle.kts); run `spotlessApply` after edits.
- Write explicit imports the first time: Spotless forbids wildcard imports and cannot auto-fix them.

- Lombok is available: purely static classes use `@UtilityClass` (stateful singletons/stores keep
  their own setup).
- A class with 3+ annotated parameters uses `javax.annotation.ParametersAreNonnullByDefault`
  (or `ParametersAreNullableByDefault`) at class level instead of repeating per-parameter
  annotations; explicitly mark only `@Nullable` parameters. Return-type annotations are
  still written out (`@Nullable`/`@Nonnull`).
- Public methods carry explicit nullability everywhere: parameters via the class-level
  default or per-parameter annotations, and non-void return types always annotated
  (`@Nullable`/`@Nonnull`). Internal methods are exempt.
- Public API gets javadoc; blocks open with `/**` on its own line and close with ` */`. Classes named in
  `{@code ...}` must be imported and written by short name; use a fully-qualified name only when the
  short name conflicts with an existing import.
- All code lives under `net.guizhanss.minecraft.guizhanlib`; never extend or subclass inside
  the library's own (`net.guizhanss.guizhanlib`) packages.
- `updater.universal` is internal plumbing — consumer plugins integrate only through
  `net.guizhanss.minecraft.guizhanlib.updater.GuizhanUpdater`.
- The legacy shell `net.guizhanss.guizhanlibplugin.updater.GuizhanUpdater` is frozen (43
  active consumer repos): never delete or extend it.
- Do NOT create classes under `net.guizhanss.guizhanlib.*`: that root package belongs to the
  shaded guizhanlib-all library (split-package risk with upstream additions). It is also
  deliberately NOT relocated — guizhanlib-all ships from Maven Central, so do not add it to
  shadowJar relocate.
- Comments and key layout in `config.yml`/`updater.yml` are content: touch only the requested
  block, and verify comment persistence with a save-and-reload probe before reporting done.
- Version lives only in `gradle.properties`; snapshot versions publish without tags, formal
  versions also tag `v<version>` and create a GitHub release.
- The Guizhan resource site watches `master` and auto-builds every change; non-version-update
  commits must end with `[ci skip]` in the commit message.
