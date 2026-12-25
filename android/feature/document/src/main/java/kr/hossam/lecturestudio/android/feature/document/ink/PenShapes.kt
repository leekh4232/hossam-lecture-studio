// 1.0.0의 표시 애너테이션에 RestrictTo가 붙어 있어 lint가 앱에서 쓰지 못할 것으로 봄. 형식들은 공개임
@file:Suppress("RestrictedApi")
@file:OptIn(ExperimentalCustomShapeWorkflowApi::class)

package kr.hossam.lecturestudio.android.feature.document.ink

import android.graphics.Canvas
import android.graphics.Matrix
import androidx.ink.authoring.CompletedShapeRenderer
import androidx.ink.authoring.ExperimentalCustomShapeWorkflowApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.authoring.InProgressShapesView
import androidx.ink.authoring.ShapeWorkflow
import androidx.ink.geometry.Box
import androidx.ink.geometry.ImmutableBox
import androidx.ink.strokes.StrokeInputBatch
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.union

// Ink의 저지연 화면에 [PenDrawing]을 그림. Ink 1.0.0의 붓으로는 쪽에 고정된 결을 낼 수 없어, 그리는 일만 앱이 맡음

internal typealias PenShapesView = InProgressShapesView<PenDrawing, PenShape, PenDrawing>

/** 긋는 중인 [PenDrawing]. 점은 [PenDrawing]이 따로 받으므로 Ink가 주는 입력은 쓰지 않음. 그리는 스레드에서만 부름 */
internal class PenShape : InProgressShape<PenDrawing, PenDrawing> {
    lateinit var drawing: PenDrawing
        private set
    private var finished = false
    private var drawn: FloatRect? = null
    private var updated: FloatRect? = null

    override fun start(
        shapeSpec: PenDrawing,
        systemElapsedTimeMillis: Long,
    ) {
        drawing = shapeSpec
        finished = false
        drawn = null
        updated = null
    }

    override fun enqueueInputs(
        realInputs: StrokeInputBatch,
        predictedInputs: StrokeInputBatch,
    ) = Unit

    override fun changesWithTime() = false

    override fun update(shapeDurationMillis: Long) {
        val changed = drawing.update(finished) ?: return
        drawn = drawn?.union(changed) ?: changed
        updated = updated?.union(changed) ?: changed
    }

    override fun cancel() {
        updated = drawn
    }

    override fun getUpdatedRegion(): Box? = updated?.let { ImmutableBox.fromTwoPoints(it.left, it.top, it.right, it.bottom) }

    override fun resetUpdatedRegion() {
        updated = null
    }

    override fun finishInput() {
        finished = true
    }

    override fun forceCompletion() = Unit

    override fun getCompletedShape(): PenDrawing? = drawing.takeIf { finished }
}

internal object PenWorkflow : ShapeWorkflow<PenDrawing, PenShape, PenDrawing> {
    override fun getShapeType(shapeSpec: PenDrawing) = 0

    override fun create(shapeType: Int) = PenShape()

    // 두 곳 모두 캔버스에 쪽에서 화면으로 옮기는 행렬이 이미 걸려 있음
    override val inProgressShapeRenderer =
        object : InProgressShapeRenderer<PenShape> {
            override fun draw(
                canvas: Canvas,
                shape: PenShape,
                strokeToScreenTransform: Matrix,
            ) = shape.drawing.draw(canvas)
        }

    override val completedShapeRenderer =
        object : CompletedShapeRenderer<PenDrawing> {
            override fun draw(
                canvas: Canvas,
                shape: PenDrawing,
                strokeToScreenTransform: Matrix,
                systemElapsedTimeMillis: Long,
            ) = shape.draw(canvas)
        }
}
