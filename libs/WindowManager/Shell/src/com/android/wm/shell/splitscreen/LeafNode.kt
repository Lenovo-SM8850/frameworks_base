/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.splitscreen

import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.graphics.Rect

/**
 * A terminal node in the layout tree that holds a single application task.
 *
 * @param stageTaskListener The stage task listener for the application in this node.
 * @param weight The proportional weight of this node within its parent.
 */
class LeafNode private constructor(
    private val stage: StageTaskListener?,
    private val taskId: Int,
    override var weight: Float,
    override val debugName: String?,
) : LayoutNode {

    constructor(
        stageTaskListener: StageTaskListener,
        weight: Float = 1.0f,
        debugName: String? = null,
    ) : this(stageTaskListener, INVALID_TASK_ID, weight, debugName)

    /** A leaf that only takes part in bounds calculation, without a stage. */
    constructor(taskId: Int, weight: Float) : this(null, taskId, weight, null)

    val stageTaskListener: StageTaskListener
        get() = requireNotNull(stage)

    override val bounds = Rect()
    override var parent: BranchNode? = null

    override fun toString(): String {
        return "LeafNode(${debugName ?: ""}, w=$weight, " +
                "taskId=${getNodeRootId()})"
    }

    fun getNodeRootId() : Int {
        return stage?.runningTaskInfo?.taskId ?: taskId
    }
}
