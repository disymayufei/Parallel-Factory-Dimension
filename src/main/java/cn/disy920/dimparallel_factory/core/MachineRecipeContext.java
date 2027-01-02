package cn.disy920.dimparallel_factory.core;

/** Optional Polymorph bridge. An exceptional tick never reaches its normal post-tick callback. */
public interface MachineRecipeContext {
    void dimparallel_factory$clearFailedMachine(Object machine);
}
