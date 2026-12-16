# -*- coding: utf-8 -*-
"""实体资格判定 + 枪械物品 NBT 构造。

证据：
- Bug#4：`create:super_glue` / `quark:glass_frame` / `cloudstorage:balloon` 等
  非生物被写枪 → NBT 损坏、结构 place 失败。原因为“未知 mod 默认放行”。
- v8 白名单实测不含 vindicator / piglin_brute（pirate_junk、foundry 仍是原武器），
  默认保持 v8 行为，需要时用 config.arm.extra_mobs 追加。
"""
from nbt import nbt

VANILLA_HOLDERS = {
    "minecraft:zombie", "minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager",
    "minecraft:skeleton", "minecraft:wither_skeleton", "minecraft:stray",
    "minecraft:pillager", "minecraft:evoker", "minecraft:illusioner",
    "minecraft:piglin", "minecraft:blaze",
    "minecraft:bogged", "minecraft:breeze",
    "minecraft:villager",
}

VANILLA_NON_HOLDERS = {
    "minecraft:slime", "minecraft:magma_cube", "minecraft:bat", "minecraft:cat",
    "minecraft:fox", "minecraft:squid", "minecraft:glow_squid", "minecraft:endermite",
    "minecraft:silverfish", "minecraft:spider", "minecraft:cave_spider", "minecraft:creeper",
    "minecraft:ghast", "minecraft:phantom", "minecraft:dolphin", "minecraft:turtle",
    "minecraft:shulker", "minecraft:guardian", "minecraft:elder_guardian", "minecraft:enderman",
}

# 已知会混进结构 entities 的非生物命名空间（额外保险，主判据仍是 Health/Attributes）
NON_LIVING_NAMESPACES = {
    "create", "cloudstorage", "supplementaries", "blueprint",
}


def entity_id(comp):
    tag = comp.get("id") if comp is not None else None
    return str(tag.value) if tag is not None and hasattr(tag, "value") else None


def is_living(comp):
    return comp.get("Health") is not None or comp.get("Attributes") is not None


def can_arm(comp, extra_mobs=(), include_mod_mobs=True):
    eid = entity_id(comp)
    if not eid or ":" not in eid:
        return False
    ns = eid.split(":", 1)[0]
    if eid in extra_mobs:
        return True
    if ns == "minecraft":
        if eid in VANILLA_NON_HOLDERS:
            return False
        return eid in VANILLA_HOLDERS
    if not include_mod_mobs:
        return False
    if ns in NON_LIVING_NAMESPACES:
        return False
    return is_living(comp)


def gun_item(gun_id, ammo, fire_mode, barrel=False):
    item = nbt.TAG_Compound()
    item["id"] = nbt.TAG_String("tacz:modern_kinetic_gun")
    item["count"] = nbt.TAG_Int(1)
    components = nbt.TAG_Compound()
    custom = nbt.TAG_Compound()
    custom["GunId"] = nbt.TAG_String(gun_id)
    custom["GunCurrentAmmoCount"] = nbt.TAG_Int(int(ammo))
    custom["HasBulletInBarrel"] = nbt.TAG_Byte(1 if barrel else 0)
    custom["GunFireMode"] = nbt.TAG_String(fire_mode)
    components["custom_data"] = custom
    item["components"] = components
    return item


def arm_entity(comp, gun_id, ammo, fire_mode, barrel=False):
    """主手换枪，保留副手；返回 True。"""
    offhand = nbt.TAG_Compound()
    old = comp.get("HandItems")
    if old is not None and hasattr(old, "tags") and len(old.tags) > 1:
        second = old.tags[1]
        if hasattr(second, "keys"):
            offhand = second
    hands = nbt.TAG_List(type=nbt.TAG_Compound)
    hands.tags.append(gun_item(gun_id, ammo, fire_mode, barrel))
    hands.tags.append(offhand)
    comp["HandItems"] = hands
    comp["CanPickUpLoot"] = nbt.TAG_Byte(1)
    return True


def iter_passengers(comp):
    tag = comp.get("Passengers")
    if tag is None or not hasattr(tag, "tags"):
        return
    for p in tag.tags:
        if hasattr(p, "keys"):
            yield p


def has_gun(comp):
    hi = comp.get("HandItems")
    if hi is None or not hasattr(hi, "tags") or not hi.tags:
        return False
    first = hi.tags[0]
    if not hasattr(first, "get"):
        return False
    iid = first.get("id")
    return iid is not None and hasattr(iid, "value") and "modern_kinetic_gun" in str(iid.value)


def gun_state(comp):
    """返回 (GunId, 弹匣, 上膛位)。不是枪返回 (None, 0, 0)。"""
    hi = comp.get("HandItems")
    if hi is None or not hasattr(hi, "tags") or not hi.tags:
        return None, 0, 0
    first = hi.tags[0]
    if not hasattr(first, "get"):
        return None, 0, 0
    comps = first.get("components")
    if comps is None or not hasattr(comps, "get"):
        return None, 0, 0
    custom = comps.get("custom_data")
    if custom is None or not hasattr(custom, "get"):
        return None, 0, 0
    gid = custom.get("GunId")
    count = custom.get("GunCurrentAmmoCount")
    barrel = custom.get("HasBulletInBarrel")
    return (
        str(gid.value) if gid is not None and hasattr(gid, "value") else None,
        int(count.value) if count is not None and hasattr(count, "value") else 0,
        int(barrel.value) if barrel is not None and hasattr(barrel, "value") else 0,
    )


def gun_id_of(comp):
    return gun_state(comp)[0]