package com.betamuncher.app.util

import kotlinx.coroutines.Dispatchers

/**
 * Limited-parallelism dispatcher for loading app icons via PackageManager.
 * Prevents spawning hundreds of concurrent Binder IPCs when scrolling through large app lists.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
val IconLoadDispatcher = Dispatchers.IO.limitedParallelism(4)
