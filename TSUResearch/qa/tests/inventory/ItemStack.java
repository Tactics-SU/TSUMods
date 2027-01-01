package net.minecraft.world.item;

public final class ItemStack {
    private final Item item;
    private int count;
    public ItemStack(Item item,int count) { this.item=item; this.count=count; }
    public boolean is(Item expected) { return count>0 && item==expected; }
    public int getMaxStackSize() { return 64; }
    public int getCount() { return count; }
    public void shrink(int n) { assert n>0 && n<=count; count-=n; }
}
