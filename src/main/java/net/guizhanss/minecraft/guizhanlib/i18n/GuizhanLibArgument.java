package net.guizhanss.minecraft.guizhanlib.i18n;

import net.kyori.adventure.text.Component;

import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;

/**
 * A named translation argument: the value replaces the {@code %name%} placeholder
 * in the message template when the message is rendered.
 */
@ParametersAreNonnullByDefault
public final class GuizhanLibArgument {

    private final String name;
    private final Component value;

    private GuizhanLibArgument(String name, Component value) {
        this.name = name;
        this.value = value;
    }

    @Nonnull
    public static GuizhanLibArgument of(String name, String value) {
        return new GuizhanLibArgument(name, Component.text(value));
    }

    @Nonnull
    public static GuizhanLibArgument of(String name, int value) {
        return new GuizhanLibArgument(name, Component.text(value));
    }

    @Nonnull
    public static GuizhanLibArgument of(String name, boolean value) {
        return new GuizhanLibArgument(name, Component.text(value));
    }

    @Nonnull
    public String name() {
        return name;
    }

    @Nonnull
    public Component value() {
        return value;
    }
}
