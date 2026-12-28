package io.github.mackery6969.ragdollcorpses;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Joins the Corpse mod to Sable Ragdolls. Corpse keeps the items, the access rules and the timers,
 * and a Sable ragdoll becomes the body that players see, push around and open.
 */
@Mod(RagdollCorpses.MODID)
public final class RagdollCorpses {
    public static final String MODID = "ragdoll_corpses";
    public static final Logger LOGGER = LogUtils.getLogger();

    public RagdollCorpses() {
        CorpseRagdolls.register(NeoForge.EVENT_BUS);
    }
}
