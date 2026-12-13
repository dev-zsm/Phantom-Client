package com.phantom.util.inventory.strategy;

import com.phantom.util.inventory.Result;

public interface SwapStrategy {
   boolean swap(Result var1);

   boolean swapBack(int var1, Result var2);
}
