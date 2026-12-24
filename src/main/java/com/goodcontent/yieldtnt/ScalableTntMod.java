package com.goodcontent.yieldtnt;

import com.goodcontent.yieldtnt.block.ScalableTntContent;
import com.goodcontent.yieldtnt.gametest.ScalableTntGameTests;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(ScalableTntMod.MOD_ID)
public final class ScalableTntMod {
    public static final String MOD_ID = "yield_tnt";
    public static final String POWER_DATA_KEY = "yield_tnt:blast_power";

    public ScalableTntMod() {
        final IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ScalableTntContent.BLOCKS.register(modBus);
        ScalableTntContent.ITEMS.register(modBus);
        modBus.addListener(this::addCreativeItems);
        modBus.addListener(this::registerGameTests);
        ScalableTntContent.registerDispenserBehaviors(modBus);
    }

    private void addCreativeItems(final BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
            event.accept(ScalableTntContent.LOW_YIELD_ITEM);
            event.accept(ScalableTntContent.HIGH_YIELD_ITEM);
        }
    }

    private void registerGameTests(final RegisterGameTestsEvent event) {
        event.register(ScalableTntGameTests.class);
    }
}
