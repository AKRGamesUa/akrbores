package ua.akrgames.akrbores.crafting;

import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.logging.Level;

final class RecipeBookSync {
    private final JavaPlugin plugin;
    private final Method updateRecipes;
    private LegacyAccess legacy;
    private String status = "not requested";

    RecipeBookSync(JavaPlugin plugin) {
        this.plugin = plugin;
        Method method;
        try {
            method = Server.class.getMethod("updateRecipes");
        } catch (NoSuchMethodException exception) {
            method = null;
        }
        updateRecipes = method;
    }

    void sync() {
        if (plugin.getServer().getOnlinePlayers().isEmpty()) return;
        try {
            if (updateRecipes != null) {
                updateRecipes.invoke(plugin.getServer());
                status = "server API";
                return;
            }
            if (legacy == null) legacy = new LegacyAccess(plugin.getServer());
            Object packet = legacy.createPacket();
            for (Player player : plugin.getServer().getOnlinePlayers()) legacy.send(player, packet);
            status = "legacy recipe packet";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            status = "FAILED: " + exception.getClass().getSimpleName();
            plugin.getLogger().log(Level.WARNING,
                    "Could not synchronize the recipe book. Recipes still work manually; players may need to reconnect.", exception);
        }
    }

    String debugStatus() {
        return (status.startsWith("FAILED") ? "[WARN] " : "[INFO] ") + "crafting book-sync=" + status;
    }

    private static final class LegacyAccess {
        private final Object recipeManager;
        private final Method recipes;
        private final Constructor<?> packetConstructor;
        private final Method playerHandle;
        private final Field connection;
        private final Method sendPacket;

        LegacyAccess(Server server) throws ReflectiveOperationException {
            String craftPackage = server.getClass().getPackage().getName();
            String version = craftPackage.substring(craftPackage.lastIndexOf('.') + 1);
            String oldPackage = "net.minecraft.server." + version + ".";
            Class<?> managerType = load("net.minecraft.world.item.crafting.RecipeManager",
                    "net.minecraft.world.item.crafting.CraftingManager", oldPackage + "CraftingManager");
            Class<?> packetType = load("net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket",
                    "net.minecraft.network.protocol.game.PacketPlayOutRecipeUpdate", oldPackage + "PacketPlayOutRecipeUpdate");
            Class<?> packetBase = load("net.minecraft.network.protocol.Packet", oldPackage + "Packet");
            Class<?> connectionType = load("net.minecraft.server.network.ServerGamePacketListenerImpl",
                    "net.minecraft.server.network.PlayerConnection", oldPackage + "PlayerConnection");
            Object minecraftServer = server.getClass().getMethod("getServer").invoke(server);
            recipeManager = returning(minecraftServer.getClass(), managerType).invoke(minecraftServer);
            recipes = recipeCollection(managerType);
            packetConstructor = packetType.getConstructor(Collection.class);
            playerHandle = Class.forName(craftPackage + ".entity.CraftPlayer").getMethod("getHandle");
            connection = connectionField(playerHandle.getReturnType(), connectionType);
            sendPacket = sender(connectionType, packetBase);
        }

        Object createPacket() throws ReflectiveOperationException {
            return packetConstructor.newInstance(recipes.invoke(recipeManager));
        }

        void send(Player player, Object packet) throws ReflectiveOperationException {
            Object listener = connection.get(playerHandle.invoke(player));
            if (listener != null) sendPacket.invoke(listener, packet);
        }

        private static Class<?> load(String... names) throws ClassNotFoundException {
            for (String name : names) {
                try {
                    return Class.forName(name);
                } catch (ClassNotFoundException ignored) {
                }
            }
            throw new ClassNotFoundException(String.join(", ", names));
        }

        private static Method returning(Class<?> owner, Class<?> result) throws NoSuchMethodException {
            for (Method method : owner.getMethods()) {
                if (!Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                        && method.getReturnType() == result) return method;
            }
            throw new NoSuchMethodException(owner.getName() + " -> " + result.getName());
        }

        private static Method recipeCollection(Class<?> manager) throws NoSuchMethodException {
            for (String name : new String[]{"getOrderedRecipes", "getRecipes", "b"}) {
                try {
                    Method method = manager.getMethod(name);
                    if (Collection.class.isAssignableFrom(method.getReturnType())) return method;
                } catch (NoSuchMethodException ignored) {
                }
            }
            throw new NoSuchMethodException(manager.getName() + " recipe collection");
        }

        private static Field connectionField(Class<?> player, Class<?> connection) throws NoSuchFieldException {
            for (Field field : player.getFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && connection.isAssignableFrom(field.getType())) return field;
            }
            throw new NoSuchFieldException(player.getName() + " connection");
        }

        private static Method sender(Class<?> connection, Class<?> packet) throws NoSuchMethodException {
            for (String name : new String[]{"sendPacket", "send", "a"}) {
                try {
                    return connection.getMethod(name, packet);
                } catch (NoSuchMethodException ignored) {
                }
            }
            throw new NoSuchMethodException(connection.getName() + " send packet");
        }
    }
}
