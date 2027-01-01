package com.him.dungeons.recipe;

import com.him.dungeons.HimDungeons;
import com.him.dungeons.util.ConfigUtil;
import io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Campfire;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.inventory.SmithItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmithingInventory;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.Keyed;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class RecipeService implements Listener {

    private static final class Cached {
        final long modified;
        final List<DungeonRecipe> recipes;

        Cached(long modified, List<DungeonRecipe> recipes) {
            this.modified = modified;
            this.recipes = recipes;
        }
    }

    private final HimDungeons plugin;
    private final String namespace;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private final Map<String, List<NamespacedKey>> registered = new ConcurrentHashMap<>();
    private final Set<Location> campfires = ConcurrentHashMap.newKeySet();
    private final Map<String, Integer> campfireLast = new ConcurrentHashMap<>();
    private final Map<String, Boolean> vanillaCache = new ConcurrentHashMap<>();
    private BukkitTask task;

    public RecipeService(HimDungeons plugin) {
        this.plugin = plugin;
        this.namespace = plugin.getName().toLowerCase(Locale.ROOT);
    }

    public void start() {
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickCampfires, 5L, 5L);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        campfires.clear();
        campfireLast.clear();
        unregisterAll();
        cache.clear();
        vanillaCache.clear();
    }

    public void invalidate(String dungeon) {
        if (dungeon == null) {
            unregisterAll();
            cache.clear();
        } else {
            unregisterDungeon(dungeon);
            cache.remove(dungeon);
        }
    }

    private List<DungeonRecipe> recipesFor(String dungeon) {
        if (dungeon == null) return List.of();
        File file = new File(plugin.getDataFolder(), dungeon + "/config.yml");
        long mod = file.exists() ? file.lastModified() : 0L;
        Cached c = cache.get(dungeon);
        if (c != null && c.modified == mod) return c.recipes;
        unregisterDungeon(dungeon);
        FileConfiguration cfg = ConfigUtil.getDungeonConfig(dungeon);
        List<DungeonRecipe> list = DungeonRecipe.loadAll(cfg);
        registerRuntimeRecipes(dungeon, list);
        cache.put(dungeon, new Cached(mod, list));
        return list;
    }

    private String dungeonOfWorld(String worldName) {
        if (worldName == null) return null;
        HimDungeons.DungeonInstance inst = plugin.getDungeonInstanceByWorld(worldName);
        return inst == null ? null : inst.dungeonName;
    }

    private String currentDungeonOf(Player p) {
        String world = plugin.getPlayerDungeonWorld(p.getUniqueId());
        return dungeonOfWorld(world);
    }

    private String keyPrefix(String dungeon) {
        return "recipe_" + escape(dungeon) + "_" + Integer.toUnsignedString(dungeon.hashCode(), 36) + "_";
    }

    private String escape(String raw) {
        if (raw == null) return "x";
        String s = raw.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        boolean changed = s.isEmpty();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-' || ch == '.') {
                sb.append(ch);
            } else {
                sb.append('_');
                changed = true;
            }
        }
        String out = sb.toString();
        if (changed) out = out + "_" + Integer.toUnsignedString(raw.hashCode(), 36);
        return out;
    }

    private boolean isOurRecipe(Recipe r) {
        if (!(r instanceof Keyed k)) return false;
        NamespacedKey key = k.getKey();
        return key != null && namespace.equals(key.getNamespace()) && key.getKey().startsWith("recipe_");
    }

    private boolean keyBelongsToDungeon(Keyed k, String dungeon) {
        if (k == null || dungeon == null) return false;
        NamespacedKey key = k.getKey();
        return key != null && namespace.equals(key.getNamespace())
                && key.getKey().startsWith(keyPrefix(dungeon));
    }

    private void unregisterAll() {
        for (String dungeon : new ArrayList<>(registered.keySet())) unregisterDungeon(dungeon);
        registered.clear();
    }

    private void unregisterDungeon(String dungeon) {
        List<NamespacedKey> keys = registered.remove(dungeon);
        if (keys == null) return;
        for (NamespacedKey key : keys) {
            try {
                Bukkit.removeRecipe(key);
            } catch (Throwable ignored) {
            }
        }
    }

    private void registerRuntimeRecipes(String dungeon, List<DungeonRecipe> list) {
        List<NamespacedKey> keys = new ArrayList<>();
        String prefix = keyPrefix(dungeon);
        for (DungeonRecipe r : list) {
            if (DungeonRecipe.isEmpty(r.result)) continue;
            NamespacedKey key = new NamespacedKey(plugin, prefix + escape(r.id));
            try {
                Recipe recipe = null;
                if (r.isWorkbench()) {
                    boolean any = false;
                    for (ItemStack g : r.grid) {
                        if (!DungeonRecipe.isEmpty(g)) { any = true; break; }
                    }
                    if (!any) continue;
                    if (r.shaped) {
                        ShapedRecipe shaped = new ShapedRecipe(key, r.result.clone());
                        String[] shape = new String[3];
                        List<Character> symbols = new ArrayList<>();
                        for (int row = 0; row < 3; row++) {
                            StringBuilder sb = new StringBuilder();
                            for (int col = 0; col < 3; col++) {
                                int idx = row * 3 + col;
                                if (DungeonRecipe.isEmpty(r.grid[idx])) {
                                    sb.append(' ');
                                } else {
                                    sb.append((char) ('a' + idx));
                                    symbols.add((char) ('a' + idx));
                                }
                            }
                            shape[row] = sb.toString();
                        }
                        shaped.shape(shape);
                        for (char ch : symbols) {
                            int idx = ch - 'a';
                            shaped.setIngredient(ch,
                                    new RecipeChoice.ExactChoice(single(r.grid[idx])));
                        }
                        recipe = shaped;
                    } else {
                        ShapelessRecipe shapeless = new ShapelessRecipe(key, r.result.clone());
                        for (ItemStack g : r.grid) {
                            if (DungeonRecipe.isEmpty(g)) continue;
                            shapeless.addIngredient(new RecipeChoice.ExactChoice(single(g)));
                        }
                        recipe = shapeless;
                    }
                } else if (r.isCooking()) {
                    ItemStack input = r.grid[0];
                    if (DungeonRecipe.isEmpty(input)) continue;
                    if (isVanillaCookable(r.type, input)) continue;
                    ItemStack one = input.clone();
                    one.setAmount(1);
                    RecipeChoice choice = new RecipeChoice.ExactChoice(one);
                    ItemStack res = r.result.clone();
                    res.setAmount(1);
                    if ("smoker".equals(r.type)) {
                        recipe = new SmokingRecipe(key, res, choice, (float) r.exp, Math.max(1, r.time));
                    } else if ("blast_furnace".equals(r.type)) {
                        recipe = new BlastingRecipe(key, res, choice, (float) r.exp, Math.max(1, r.time));
                    } else {
                        recipe = new FurnaceRecipe(key, res, choice, (float) r.exp, Math.max(1, r.time));
                    }
                } else if (r.isStonecutter()) {
                    ItemStack input = r.grid[0];
                    if (DungeonRecipe.isEmpty(input)) continue;
                    ItemStack one = input.clone();
                    one.setAmount(1);
                    recipe = new StonecuttingRecipe(key, r.result.clone(),
                            new RecipeChoice.ExactChoice(one));
                } else if (r.isSmithing()) {
                    if (DungeonRecipe.isEmpty(r.grid[0]) || DungeonRecipe.isEmpty(r.grid[1])
                            || DungeonRecipe.isEmpty(r.grid[2])) continue;
                    RecipeChoice template = new RecipeChoice.ExactChoice(single(r.grid[0]));
                    RecipeChoice base = new RecipeChoice.ExactChoice(single(r.grid[1]));
                    RecipeChoice addition = new RecipeChoice.ExactChoice(single(r.grid[2]));
                    recipe = new SmithingTransformRecipe(key, r.result.clone(), template, base, addition, false);
                }
                if (recipe != null) {
                    Bukkit.removeRecipe(key);
                    if (!Bukkit.addRecipe(recipe)) {
                        plugin.getLogger().warning("[Recipe] 注册原版配方失败: " + key);
                        continue;
                    }
                    keys.add(key);
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("[Recipe] 注册配方异常 " + key + ": " + t.getMessage());
            }
        }
        if (!keys.isEmpty()) registered.put(dungeon, keys);
    }

    private static ItemStack single(ItemStack it) {
        ItemStack one = it.clone();
        one.setAmount(1);
        return one;
    }

    private DungeonRecipe findCooking(String dungeon, String kind, ItemStack input) {
        for (DungeonRecipe r : recipesFor(dungeon)) {
            if (r.matchesCooking(kind, input) && !DungeonRecipe.isEmpty(r.result)) return r;
        }
        return null;
    }

    private DungeonRecipe findCampfire(String dungeon, ItemStack input) {
        for (DungeonRecipe r : recipesFor(dungeon)) {
            if (r.matchesCampfire(input) && !DungeonRecipe.isEmpty(r.result)) return r;
        }
        return null;
    }

    private DungeonRecipe findSmithing(String dungeon, ItemStack template, ItemStack base, ItemStack addition) {
        for (DungeonRecipe r : recipesFor(dungeon)) {
            if (r.matchesSmithing(template, base, addition) && !DungeonRecipe.isEmpty(r.result)) return r;
        }
        return null;
    }

    // ==================== workbench ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (!(event.getView().getPlayer() instanceof Player p)) return;
        CraftingInventory inv = event.getInventory();
        Recipe current = event.getRecipe();
        boolean ours = isOurRecipe(current);
        String dungeon = currentDungeonOf(p);
        if (current == null) {
            // Paper #1822: 结果槽有物品但无匹配配方时，取走结果会把输入格原样复制回来（材料翻倍）
            if (dungeon != null && !DungeonRecipe.isEmpty(inv.getResult())) inv.setResult(null);
            return;
        }
        if (dungeon == null) {
            if (ours) inv.setResult(null);
            return;
        }
        if (ours) {
            // 自家工作台配方已注册为原版配方，数量扣除由服务端原生处理
            if (current instanceof Keyed k && !keyBelongsToDungeon(k, dungeon)) {
                inv.setResult(null);
            }
            return;
        }
        // 原版配方与地牢配方图案一致时，替换为地牢配置的产物
        ItemStack[] matrix = inv.getMatrix();
        if (matrix == null || current == null) return;
        for (DungeonRecipe r : recipesFor(dungeon)) {
            if (!r.isWorkbench() || DungeonRecipe.isEmpty(r.result)) continue;
            if (r.matchesWorkbench(matrix)) {
                inv.setResult(r.result.clone());
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        if (!(event.getView().getPlayer() instanceof Player p)) return;
        Recipe current = event.getRecipe();
        if (!isOurRecipe(current)) return;
        String dungeon = currentDungeonOf(p);
        if (dungeon == null
                || (current instanceof Keyed k && !keyBelongsToDungeon(k, dungeon))) {
            event.setCancelled(true);
        }
    }

    // ==================== furnace / smoker / blast furnace ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onStartSmelt(FurnaceStartSmeltEvent event) {
        Block block = event.getBlock();
        String dungeon = dungeonOfWorld(block.getWorld().getName());
        Recipe recipe = event.getRecipe();
        boolean ours = isOurRecipe(recipe);
        if (dungeon == null) {
            if (ours) event.setTotalCookTime(Integer.MAX_VALUE);
            return;
        }
        String kind = kindOf(block.getType());
        if (kind == null) return;
        DungeonRecipe match = findCooking(dungeon, kind, event.getSource());
        if (match != null) {
            int t = match.time > 0 ? match.time : DungeonRecipe.defaultTime(kind);
            event.setTotalCookTime(Math.max(1, t));
        } else if (ours) {
            event.setTotalCookTime(Integer.MAX_VALUE);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSmelt(FurnaceSmeltEvent event) {
        Block block = event.getBlock();
        String dungeon = dungeonOfWorld(block.getWorld().getName());
        boolean ours = isOurRecipe(event.getRecipe());
        if (dungeon == null) {
            if (ours) event.setCancelled(true);
            return;
        }
        String kind = kindOf(block.getType());
        if (kind == null) return;
        DungeonRecipe match = findCooking(dungeon, kind, event.getSource());
        if (match != null) {
            event.setResult(match.result.clone());
        } else if (ours) {
            event.setCancelled(true);
        }
    }

    // ==================== smithing table ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        if (!(event.getView().getPlayer() instanceof Player p)) return;
        String dungeon = currentDungeonOf(p);
        SmithingInventory inv = event.getInventory();
        Recipe current = inv.getRecipe();
        boolean ours = isOurRecipe(current);
        if (dungeon == null) {
            if (ours) event.setResult(null);
            return;
        }
        DungeonRecipe match = findSmithing(dungeon,
                inv.getInputTemplate(), inv.getInputEquipment(), inv.getInputMineral());
        if (match != null) {
            event.setResult(match.result.clone());
        } else if (ours) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSmithItem(SmithItemEvent event) {
        if (!(event.getView().getPlayer() instanceof Player p)) return;
        Recipe current = event.getInventory().getRecipe();
        if (!isOurRecipe(current)) return;
        String dungeon = currentDungeonOf(p);
        if (dungeon == null) {
            event.setCancelled(true);
            return;
        }
        if (current instanceof Keyed k && !keyBelongsToDungeon(k, dungeon)) {
            DungeonRecipe match = findSmithing(dungeon,
                    event.getInventory().getInputTemplate(),
                    event.getInventory().getInputEquipment(),
                    event.getInventory().getInputMineral());
            if (match == null) event.setCancelled(true);
        }
    }

    // ==================== stonecutter ====================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStonecutterSelect(PlayerStonecutterRecipeSelectEvent event) {
        Player p = event.getPlayer();
        StonecuttingRecipe selected = event.getStonecuttingRecipe();
        if (!isOurRecipe(selected)) return;
        String dungeon = currentDungeonOf(p);
        if (dungeon == null || !keyBelongsToDungeon(selected, dungeon)) {
            event.setCancelled(true);
        }
    }

    // ==================== campfire ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null) return;
        String dungeon = dungeonOfWorld(block.getWorld().getName());
        if (dungeon == null) return;
        recipesFor(dungeon);
        if (!isCampfireBlock(block.getType())) return;
        Location loc = block.getLocation();
        campfires.add(loc);
        EquipmentSlot hand = event.getHand();
        if (hand == null) return;
        Player p = event.getPlayer();
        PlayerInventory pinv = p.getInventory();
        ItemStack held = hand == EquipmentSlot.OFF_HAND ? pinv.getItemInOffHand() : pinv.getItemInMainHand();
        if (DungeonRecipe.isEmpty(held)) return;
        DungeonRecipe recipe = findCampfire(dungeon, held);
        if (recipe == null) return;
        if (!(block.getState() instanceof Campfire campfire)) return;
        int slot = -1;
        for (int i = 0; i < campfire.getSize(); i++) {
            if (DungeonRecipe.isEmpty(campfire.getItem(i))) {
                slot = i;
                break;
            }
        }
        if (slot < 0) return;
        event.setCancelled(true);
        ItemStack one = held.clone();
        one.setAmount(1);
        campfire.setItem(slot, one);
        int total = Math.max(1, recipe.time > 0 ? recipe.time : DungeonRecipe.defaultTime("campfire"));
        campfire.setCookTimeTotal(slot, total + 20);
        campfire.setCookTime(slot, 0);
        campfire.startCooking(slot);
        campfire.update(true, false);
        if (p.getGameMode() != GameMode.CREATIVE) {
            if (held.getAmount() <= 1) {
                if (hand == EquipmentSlot.OFF_HAND) pinv.setItemInOffHand(null);
                else pinv.setItemInMainHand(null);
            } else {
                held.setAmount(held.getAmount() - 1);
                if (hand == EquipmentSlot.OFF_HAND) pinv.setItemInOffHand(held);
                else pinv.setItemInMainHand(held);
            }
        }
    }

    private void tickCampfires() {
        if (campfires.isEmpty()) return;
        for (Location loc : new ArrayList<>(campfires)) {
            if (loc.getWorld() == null) {
                campfires.remove(loc);
                continue;
            }
            Block block = loc.getBlock();
            if (!isCampfireBlock(block.getType())) {
                campfires.remove(loc);
                continue;
            }
            String dungeon = dungeonOfWorld(loc.getWorld().getName());
            if (dungeon == null) {
                campfires.remove(loc);
                continue;
            }
            if (!(block.getState() instanceof Campfire campfire)) continue;
            boolean changed = false;
            boolean lit = true;
            if (block.getBlockData() instanceof org.bukkit.block.data.type.Campfire data) {
                lit = data.isLit();
            }
            int size = campfire.getSize();
            String locKey = campfireKey(loc);
            for (int i = 0; i < size; i++) {
                String slotKey = locKey + ":" + i;
                ItemStack item = campfire.getItem(i);
                if (DungeonRecipe.isEmpty(item)) {
                    campfireLast.remove(slotKey);
                    continue;
                }
                DungeonRecipe recipe = findCampfire(dungeon, item);
                if (recipe == null) {
                    campfireLast.remove(slotKey);
                    continue;
                }
                int target = Math.max(1, recipe.time > 0 ? recipe.time : DungeonRecipe.defaultTime("campfire"));
                int total = target + 20;
                if (campfire.isCookingDisabled(i)) {
                    campfire.startCooking(i);
                    campfire.setCookTime(i, 0);
                    campfire.setCookTimeTotal(i, total);
                    changed = true;
                } else if (campfire.getCookTimeTotal(i) != total) {
                    campfire.setCookTimeTotal(i, total);
                    changed = true;
                }
                boolean vanilla = isVanillaCookable("campfire", item);
                int prog = campfire.getCookTime(i);
                int advance = prog;
                Integer last = campfireLast.put(slotKey, prog);
                if (!vanilla && last != null && last == prog && lit) {
                    advance = prog + 5;
                }
                if (advance >= target) {
                    campfireLast.remove(slotKey);
                    finishCampfire(campfire, i, recipe, total);
                    changed = true;
                } else if (advance != prog) {
                    campfire.setCookTime(i, advance);
                    campfireLast.put(slotKey, advance);
                    changed = true;
                }
            }
            if (changed) campfire.update(true, false);
        }
    }

    private static void finishCampfire(Campfire campfire, int slot, DungeonRecipe recipe, int total) {
        campfire.setItem(slot, recipe.result.clone());
        campfire.setCookTime(slot, 0);
        campfire.setCookTimeTotal(slot, Integer.MAX_VALUE);
    }

    private static boolean isCampfireBlock(Material mat) {
        return mat == Material.CAMPFIRE || mat == Material.SOUL_CAMPFIRE;
    }

    private static String campfireKey(Location loc) {
        String world = loc.getWorld() == null ? "" : loc.getWorld().getUID().toString();
        return world + ":" + loc.getBlockX() + ":" + loc.getBlockY() + ":" + loc.getBlockZ();
    }

    // ==================== tracking helpers ====================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getView().getPlayer() instanceof Player p) {
            String dungeon = currentDungeonOf(p);
            if (dungeon != null) recipesFor(dungeon);
        }
        Inventory top = event.getInventory();
        if (top == null) return;
        InventoryHolder holder = top.getHolder();
        if (holder instanceof org.bukkit.block.Furnace furnace) {
            // vanilla furnace ticks itself; nothing extra to register
            recipesFor(dungeonOfWorld(furnace.getWorld().getName()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getView().getPlayer() instanceof Player p) {
            String dungeon = currentDungeonOf(p);
            if (dungeon != null) recipesFor(dungeon);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getPlayer() instanceof Player p) {
            String dungeon = currentDungeonOf(p);
            if (dungeon != null) recipesFor(dungeon);
        }
    }

    private static String kindOf(Material mat) {
        if (mat == Material.FURNACE) return "furnace";
        if (mat == Material.SMOKER) return "smoker";
        if (mat == Material.BLAST_FURNACE) return "blast_furnace";
        return null;
    }

    private boolean isVanillaCookable(String kind, ItemStack input) {
        if (DungeonRecipe.isEmpty(input)) return false;
        String key = kind + "|" + input.getType().name();
        Boolean cached = vanillaCache.get(key);
        if (cached != null) return cached;
        boolean result = false;
        try {
            for (Recipe r : Bukkit.getRecipesFor(input)) {
                if (isOurRecipe(r)) continue;
                if ("furnace".equals(kind) && r instanceof FurnaceRecipe) {
                    result = true;
                    break;
                }
                if ("smoker".equals(kind) && r instanceof SmokingRecipe) {
                    result = true;
                    break;
                }
                if ("blast_furnace".equals(kind) && r instanceof BlastingRecipe) {
                    result = true;
                    break;
                }
                if ("campfire".equals(kind) && r instanceof CampfireRecipe) {
                    result = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        vanillaCache.put(key, result);
        return result;
    }
}
