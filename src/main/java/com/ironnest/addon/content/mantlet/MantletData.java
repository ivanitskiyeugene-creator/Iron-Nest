package com.ironnest.addon.content.mantlet;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side persistent storage of mounted gun mantlets, per dimension.
 */
public class MantletData extends SavedData {

    public static final String NAME = "ironnest_mantlets";

    private final Map<UUID, MantletLink> links = new LinkedHashMap<>();

    public static SavedData.Factory<MantletData> factory() {
        return new SavedData.Factory<>(MantletData::new, MantletData::load, null);
    }

    public Collection<MantletLink> links() {
        return links.values();
    }

    public MantletLink get(UUID id) {
        return links.get(id);
    }

    public void put(MantletLink link) {
        links.put(link.getId(), link);
        setDirty();
    }

    public boolean remove(UUID id) {
        boolean removed = links.remove(id) != null;
        if (removed) setDirty();
        return removed;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (MantletLink link : links.values()) list.add(link.save());
        tag.put("Mantlets", list);
        return tag;
    }

    public static MantletData load(CompoundTag tag, HolderLookup.Provider registries) {
        MantletData data = new MantletData();
        ListTag list = tag.getList("Mantlets", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            MantletLink link = MantletLink.load(list.getCompound(i));
            data.links.put(link.getId(), link);
        }
        return data;
    }

    public List<MantletLink> copyLinks() {
        return new ArrayList<>(links.values());
    }
}
