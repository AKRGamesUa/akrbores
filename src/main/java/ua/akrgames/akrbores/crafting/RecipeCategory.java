package ua.akrgames.akrbores.crafting;

import org.bukkit.inventory.ShapedRecipe;
import java.lang.reflect.Method;
import java.util.Locale;

enum RecipeCategory {
    AUTO, BUILDING, REDSTONE, EQUIPMENT, MISC;

    private static final Method SET_CATEGORY = findSetter();

    static RecipeCategory parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("category must be AUTO, BUILDING, REDSTONE, EQUIPMENT or MISC");
        }
    }

    private static Method findSetter() {
        try {
            Class<?> category = Class.forName("org.bukkit.inventory.recipe.CraftingBookCategory");
            return ShapedRecipe.class.getMethod("setCategory", category);
        } catch (ClassNotFoundException | NoSuchMethodException exception) {
            return null;
        }
    }

    static boolean isSupported() {
        return SET_CATEGORY != null;
    }

    boolean apply(ShapedRecipe recipe) {
        if (this == AUTO) return true;
        if (!isSupported()) return false;
        try {
            Object category = SET_CATEGORY.getParameterTypes()[0].getMethod("valueOf", String.class).invoke(null, name());
            SET_CATEGORY.invoke(recipe, category);
            return true;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException("could not apply recipe category " + name(), exception);
        }
    }
}
