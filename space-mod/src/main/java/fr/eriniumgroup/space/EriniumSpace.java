package fr.eriniumgroup.space;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

@Mod(EriniumSpace.ID)
public final class EriniumSpace {
    public static final String ID = "eriniumspace";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EriniumSpace() {
        LOGGER.info("Erinium Space: loading");
    }
}
