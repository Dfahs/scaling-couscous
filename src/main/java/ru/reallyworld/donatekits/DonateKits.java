package ru.reallyworld.donatekits;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class DonateKits extends JavaPlugin implements Listener {
    private final MiniMessage mm = MiniMessage.miniMessage();
    private File cooldownFile;
    private YamlConfiguration cooldowns;
    private final Map<Integer, String> slotToKit = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        cooldownFile = new File(getDataFolder(), "cooldowns.yml");
        if (!cooldownFile.exists()) {
            try { cooldownFile.createNewFile(); } catch (IOException ignored) {}
        }
        cooldowns = YamlConfiguration.loadConfiguration(cooldownFile);
        Bukkit.getPluginManager().registerEvents(this, this);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("reset")) {
            if (!sender.hasPermission("donatekits.admin")) {
                sender.sendMessage(mm.deserialize("<red>У вас нет прав на эту команду!"));
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(mm.deserialize("<red>Использование: /kit reset <игрок> <набор>"));
                return true;
            }
            Player target = Bukkit.getPlayer(args[1]);
            String uuid = target != null ? target.getUniqueId().toString() : Bukkit.getOfflinePlayer(args[1]).getUniqueId().toString();
            cooldowns.set(uuid + "." + args[2].toLowerCase(), null);
            saveCooldowns();
            sender.sendMessage(mm.deserialize("<green>Перезарядка набора <yellow>" + args[2] + " <green>сброшена для игрока <white>" + args[1]));
            return true;
        }

        if (!(sender instanceof Player player)) return true;

        if (args.length == 0) {
            openMainMenu(player);
            return true;
        }

        claimKit(player, args[0].toLowerCase());
        return true;
    }

    private void openMainMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, mm.deserialize("<dark_gray>Наборы привилегий"));
        slotToKit.clear();
        ConfigurationSection kits = getConfig().getConfigurationSection("kits");
        if (kits == null) return;

        int slot = 10;
        for (String key : kits.getKeys(false)) {
            if (slot == 17) slot = 19;
            if (slot >= 26) break;

            Material mat = Material.matchMaterial(kits.getString(key + ".icon", "CHEST"));
            ItemStack item = new ItemStack(mat != null ? mat : Material.CHEST);
            ItemMeta meta = item.getItemMeta();
            meta.displayName(mm.deserialize(kits.getString(key + ".name", key.toUpperCase())));

            List<Component> lore = new ArrayList<>();
            lore.add(Component.empty());
            if (!player.hasPermission("donatekits.kit." + key)) {
                lore.add(mm.deserialize("<red>✖ Недоступно для вашей привилегии"));
            } else {
                long rem = getRemainingSeconds(player, key);
                if (rem <= 0) {
                    lore.add(mm.deserialize("<green>✔ Доступно к получению"));
                } else {
                    lore.add(mm.deserialize("<gold>⏳ Перезарядка: <white>" + formatTime(rem)));
                }
            }
            lore.add(Component.empty());
            lore.add(mm.deserialize("<yellow>ЛКМ <gray>- Получить набор"));
            lore.add(mm.deserialize("<aqua>ПКМ <gray>- Посмотреть содержимое"));
            meta.lore(lore);
            item.setItemMeta(meta);

            inv.setItem(slot, item);
            slotToKit.put(slot, key);
            slot++;
        }
        player.openInventory(inv);
    }

    private void openPreviewMenu(Player player, String kitKey) {
        String rankName = getConfig().getString("kits." + kitKey + ".name", kitKey.toUpperCase());
        Inventory inv = Bukkit.createInventory(null, 54, mm.deserialize("<dark_gray>Просмотр набора " + rankName));
        List<String> items = getConfig().getStringList("kits." + kitKey + ".items");

        int slot = 0;
        for (String line : items) {
            if (slot >= 45) break;
            inv.setItem(slot++, parseItem(line));
        }

        ItemStack back = new ItemStack(Material.BARRIER);
        ItemMeta bMeta = back.getItemMeta();
        bMeta.displayName(mm.deserialize("<red>Назад к спискам наборов"));
        back.setItemMeta(bMeta);
        inv.setItem(49, back);

        player.openInventory(inv);
    }

    private void claimKit(Player player, String key) {
        if (!getConfig().contains("kits." + key)) {
            player.sendMessage(mm.deserialize("<red>Такого набора не существует!"));
            return;
        }
        if (!player.hasPermission("donatekits.kit." + key)) {
            player.sendMessage(mm.deserialize("<red>У вас нет доступа к этому набору!"));
            return;
        }
        long rem = getRemainingSeconds(player, key);
        if (rem > 0) {
            player.sendMessage(mm.deserialize("<red>Набор на перезарядке! Осталось: <yellow>" + formatTime(rem)));
            return;
        }

        List<String> items = getConfig().getStringList("kits." + key + ".items");
        for (String line : items) {
            ItemStack item = parseItem(line);
            HashMap<Integer, ItemStack> left = player.getInventory().addItem(item);
            for (ItemStack drop : left.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }

        int cd = getConfig().getInt("kits." + key + ".cooldown", 86400);
        cooldowns.set(player.getUniqueId() + "." + key, System.currentTimeMillis() + (cd * 1000L));
        saveCooldowns();
        player.sendMessage(mm.deserialize("<green>Вы успешно получили набор " + getConfig().getString("kits." + key + ".name", key)));
    }

    private ItemStack parseItem(String line) {
        String[] parts = line.split(" ");
        Material mat = Material.matchMaterial(parts[0].toUpperCase());
        if (mat == null) mat = Material.STONE;
        int amount = parts.length > 1 ? Integer.parseInt(parts[1]) : 1;
        ItemStack item = new ItemStack(mat, amount);
        ItemMeta meta = item.getItemMeta();

        for (int i = 2; i < parts.length; i++) {
            String[] ench = parts[i].split(":");
            if (ench.length == 2) {
                if (ench[0].equalsIgnoreCase("potion") && meta instanceof PotionMeta pm) {
                    try { pm.setBasePotionType(PotionType.valueOf(ench[1].toUpperCase())); } catch (Exception ignored) {}
                    continue;
                }
                Enchantment e = Enchantment.getByKey(NamespacedKey.minecraft(ench[0].toLowerCase()));
                if (e != null) {
                    int lvl = Integer.parseInt(ench[1]);
                    if (meta instanceof EnchantmentStorageMeta esm) {
                        esm.addStoredEnchant(e, lvl, true);
                    } else {
                        meta.addEnchant(e, lvl, true);
                    }
                }
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player player)) return;
        String title = MiniMessage.miniMessage().serialize(e.getView().title());
        if (title.contains("Наборы привилегий")) {
            e.setCancelled(true);
            String key = slotToKit.get(e.getRawSlot());
            if (key == null) return;
            if (e.isRightClick()) {
                openPreviewMenu(player, key);
            } else {
                player.closeInventory();
                claimKit(player, key);
            }
        } else if (title.contains("Просмотр набора")) {
            e.setCancelled(true);
            if (e.getRawSlot() == 49) {
                openMainMenu(player);
            }
        }
    }

    private long getRemainingSeconds(Player p, String key) {
        long end = cooldowns.getLong(p.getUniqueId() + "." + key, 0);
        return (end - System.currentTimeMillis()) / 1000L;
    }

    private String formatTime(long sec) {
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        return h + "ч. " + m + "м.";
    }

    private void saveCooldowns() {
        try { cooldowns.save(cooldownFile); } catch (IOException ignored) {}
    }
}
