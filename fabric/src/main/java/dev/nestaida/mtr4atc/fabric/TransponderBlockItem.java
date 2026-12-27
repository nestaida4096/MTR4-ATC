package dev.nestaida.mtr4atc.fabric;

import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.util.ActionResult;

/** Assigns immutable initial ownership to the player who places the terminal. */
public final class TransponderBlockItem extends BlockItem {
    public TransponderBlockItem(Block block, Settings settings) { super(block, settings); }

    @Override
    public ActionResult place(ItemPlacementContext context) {
        ActionResult result = super.place(context);
        if (result.isAccepted() && context.getPlayer() != null
                && context.getWorld().getBlockEntity(context.getBlockPos()) instanceof TransponderBlockEntity terminal) {
            terminal.assignOwnerIfAbsent(context.getPlayer().getUuid());
        }
        return result;
    }
}
