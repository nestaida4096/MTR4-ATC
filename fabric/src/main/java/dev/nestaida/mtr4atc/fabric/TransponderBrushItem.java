package dev.nestaida.mtr4atc.fabric;

import net.minecraft.item.Item;

/** Client interaction is handled by the client initializer; server writes are handled by a validated packet. */
public final class TransponderBrushItem extends Item {
    public TransponderBrushItem(Settings settings) { super(settings); }
}
