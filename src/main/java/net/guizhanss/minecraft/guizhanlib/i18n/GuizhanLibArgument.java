package net.guizhanss.minecraft.guizhanlib.i18n;

import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import net.kyori.adventure.text.Component;

/**
 * A named translation argument: the value replaces the {@code %name%} placeholder in the message
 * template when the message is rendered.
 */
@ParametersAreNonnullByDefault
public final class GuizhanLibArgument {

    private final String name;
    private final Component value;

    private GuizhanLibArgument(String name, Component value) {
        this.name = name;
        this.value = value;
    }

    /**
     * Creates a translation argument from text.
     *
     * @param name the placeholder name
     * @param value the replacement text
     * @return the named argument
     */
    @Nonnull
    public static GuizhanLibArgument of(String name, String value) {
        return new GuizhanLibArgument(name, Component.text(value));
    }

    /**
     * Creates a translation argument from an integer.
     *
     * @param name the placeholder name
     * @param value the replacement number
     * @return the named argument
     */
    @Nonnull
    public static GuizhanLibArgument of(String name, int value) {
        return new GuizhanLibArgument(name, Component.text(value));
    }

    /**
     * Creates a translation argument from a boolean.
     *
     * @param name the placeholder name
     * @param value the replacement boolean
     * @return the named argument
     */
    @Nonnull
    public static GuizhanLibArgument of(String name, boolean value) {
        return new GuizhanLibArgument(name, Component.text(value));
    }

    /**
     * Identifies the placeholder to replace.
     *
     * @return the placeholder name
     */
    @Nonnull
    public String name() {
        return name;
    }

    /**
     * Supplies the component inserted into the translated message.
     *
     * @return the replacement component
     */
    @Nonnull
    public Component value() {
        return value;
    }
}
