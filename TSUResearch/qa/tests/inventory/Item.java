package net.minecraft.world.item;

// Test double for identity only. Never on the build or CoreTest classpath.
public record Item(String name) {
    public ItemStack getDefaultInstance() { return new ItemStack(this,1); }
}
