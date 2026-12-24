package ua.akrgames.akrbores.crafting;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

record RecipeDefinition(List<String> shape, Map<Character, Material> ingredients, RecipeCategory category) {
    static RecipeDefinition read(ConfigurationSection section) {
        List<String> shape = section.getStringList("shape");
        if (shape.isEmpty() || shape.size() > 3) throw new IllegalArgumentException("shape must have 1..3 rows");
        int width = shape.get(0).length();
        if (width < 1 || width > 3) throw new IllegalArgumentException("shape must have 1..3 columns");
        Set<Character> used = new HashSet<>();
        for (String row : shape) {
            if (row.length() != width) throw new IllegalArgumentException("shape rows must have equal width");
            for (char symbol : row.toCharArray()) if (symbol != ' ') used.add(symbol);
        }
        if (used.isEmpty()) throw new IllegalArgumentException("shape cannot be empty");
        ConfigurationSection ingredients = section.getConfigurationSection("ingredients");
        if (ingredients == null) throw new IllegalArgumentException("ingredients section missing");
        Map<Character, Material> materials = new HashMap<>();
        for (String symbol : ingredients.getKeys(false)) {
            if (symbol.length() != 1 || symbol.charAt(0) == ' ' || !used.contains(symbol.charAt(0)))
                throw new IllegalArgumentException("unused/invalid ingredient symbol: " + symbol);
            String id = ingredients.getString(symbol, "").toUpperCase(Locale.ROOT);
            Material material = Material.getMaterial(id);
            if (material == null || material.isAir() || !material.isItem())
                throw new IllegalArgumentException("invalid ingredient material: " + id);
            materials.put(symbol.charAt(0), material);
        }
        if (!materials.keySet().equals(used)) throw new IllegalArgumentException("every shape symbol needs an ingredient");
        return new RecipeDefinition(List.copyOf(shape), Map.copyOf(materials),
                RecipeCategory.parse(section.getString("category", "AUTO")));
    }
}
