package com.him.dungeons.util;

import org.bukkit.Bukkit;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 统一 BlockEntity 序列化工具（反射实现）。
 * 避开了 Paper API 各种数据格式转换（JSON/Map）引发的 NBT 丢失问题。
 */
public final class BlockEntityNbtHelper {

    private BlockEntityNbtHelper() {}

    private static Method methodGetSnapshotNBT;  // CraftBlockEntityState#getSnapshotNBT
    private static Method methodGetTileEntity;   // CraftBlockEntityState#getTileEntity
    private static Method methodLoad;            // TileEntity#load(net.minecraft.nbt.CompoundTag)

    private static Class<?> classNbtIo;          // net.minecraft.nbt.NbtIo
    private static Method methodWrite;           // NbtIo#write(CompoundTag, DataOutput)
    private static Method methodRead;            // NbtIo#read(DataInput)
    private static Object nbtAccounter;
    private static Method methodLoadData;

    static {
        try {
            Class<?> craftBlockEntityStateClass = Class.forName("org.bukkit.craftbukkit.block.CraftBlockEntityState");
            Class<?> compoundTagClass = Class.forName("net.minecraft.nbt.CompoundTag");

            // 获取 getSnapshotNBT
            methodGetSnapshotNBT = craftBlockEntityStateClass.getMethod("getSnapshotNBT");

            // 获取 loadData 方法（可能是 protected，需要 setAccessible）
            for (Method m : craftBlockEntityStateClass.getDeclaredMethods()) {
                if (m.getName().equals("loadData") && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    methodLoadData = m;
                    break;
                }
            }
            if (methodLoadData == null) {
                throw new NoSuchMethodException("loadData(CompoundTag) not found");
            }

            // 4. 定位 NbtIo 类及其读写方法
            classNbtIo = Class.forName("net.minecraft.nbt.NbtIo");
            
            // 4.1 查找写方法：优先 write(CompoundTag, DataOutput)，其次 writeCompressed(CompoundTag, OutputStream)
            for (Method m : classNbtIo.getMethods()) {
                if (m.getParameterCount() != 2) continue;
                Class<?>[] params = m.getParameterTypes();
                if (params[0].equals(compoundTagClass)) {
                    if (m.getName().equals("write") && java.io.DataOutput.class.isAssignableFrom(params[1])) {
                        methodWrite = m;
                        break;
                    }
                    if (m.getName().equals("writeCompressed") && java.io.OutputStream.class.isAssignableFrom(params[1])) {
                        methodWrite = m;
                        break;
                    }
                }
            }
            if (methodWrite == null) {
                throw new NoSuchMethodException("No suitable NbtIo write method found");
            }

            // 4.2 查找读方法：优先 read(DataInput, NbtAccounter)，其次 readCompressed(InputStream, NbtAccounter)
            // 注意：1.20.5+ 的 read 方法通常需要 NbtAccounter 参数
            for (Method m : classNbtIo.getMethods()) {
                if (m.getParameterCount() < 1) continue;
                Class<?>[] params = m.getParameterTypes();
                if (java.io.DataInput.class.isAssignableFrom(params[0]) || java.io.InputStream.class.isAssignableFrom(params[0])) {
                    if (m.getName().equals("read") || m.getName().equals("readCompressed")) {
                        methodRead = m;
                        break;
                    }
                }
            }
            if (methodRead == null) {
                throw new NoSuchMethodException("No suitable NbtIo read method found");
            }
            
            // 如果 read 方法需要 NbtAccounter，我们需要为它准备一个实例
            if (methodRead.getParameterCount() == 2) {
                // 这里我们简单实例化一个 NbtAccounter，实际中可能需要根据情况调整配额
                Class<?> nbtAccounterClass = Class.forName("net.minecraft.nbt.NbtAccounter");
                nbtAccounter = nbtAccounterClass.getConstructor(long.class).newInstance(Long.MAX_VALUE);
            }

        } catch (Throwable t) {
            Bukkit.getLogger().warning("[BlockEntity] NMS 反射初始化失败，方块实体将无法完整保存: " + t.getMessage());
            t.printStackTrace(); // 打印堆栈以便调试
        }
    }

    /** 序列化：BlockState -> byte[] */
    public static byte[] serialize(BlockState state) {
        if (!(state instanceof TileState)) return null;
        try {
            Object compoundTag = methodGetSnapshotNBT.invoke(state);
            if (compoundTag == null) return null;

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            // 根据 methodWrite 的参数类型，选择 DataOutputStream 或直接使用 baos
            if (methodWrite.getParameterTypes()[1] == java.io.DataOutput.class) {
                try (DataOutputStream dos = new DataOutputStream(baos)) {
                    methodWrite.invoke(null, compoundTag, dos);
                }
            } else {
                methodWrite.invoke(null, compoundTag, baos);
            }
            return baos.toByteArray();
        } catch (Throwable t) {
            Bukkit.getLogger().warning("[BlockEntity] 序列化失败: " + t.getMessage());
            return null;
        }
    }

    /** 反序列化：byte[] -> BlockState */
    public static void deserialize(BlockState state, byte[] data) {
        if (!(state instanceof TileState) || data == null) return;
        try {
            ByteArrayInputStream bais = new ByteArrayInputStream(data);
            Object compoundTag;
            // 根据 methodRead 的参数类型，选择 DataInputStream 或直接使用 bais
            if (methodRead.getParameterCount() == 2) {
                compoundTag = methodRead.invoke(null, new DataInputStream(bais), nbtAccounter);
            } else {
                if (methodRead.getParameterTypes()[0] == java.io.DataInput.class) {
                    try (DataInputStream dis = new DataInputStream(bais)) {
                        compoundTag = methodRead.invoke(null, dis);
                    }
                } else {
                    compoundTag = methodRead.invoke(null, bais);
                }
            }

            // 直接调用 loadData，将 NBT 应用到 BlockState
            methodLoadData.invoke(state, compoundTag);
            // 之后调用 update 将 BlockState 写回世界
            state.update(false, false);
        } catch (Throwable t) {
            Bukkit.getLogger().warning("[BlockEntity] 反序列化失败: " + t.getMessage());
        }
    }
}