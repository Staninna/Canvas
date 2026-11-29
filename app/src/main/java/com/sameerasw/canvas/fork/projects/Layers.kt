package com.sameerasw.canvas.fork.projects

import androidx.annotation.Keep
import com.sameerasw.canvas.data.TextItem
import com.sameerasw.canvas.model.DrawStroke

/** A drawing layer on a page: its items can be hidden or locked together. */
@Keep
data class Layer(
    val id: Long = 0L,
    val name: String = "",
    val hidden: Boolean = false,
    val locked: Boolean = false
) {
    companion object {
        /** The one layer of a page from before layers (its items have layer 0). */
        val DEFAULT = Layer(0L, "")
    }
}

/** The page's layers, bottom first (never empty). */
val PageContent.layerList: List<Layer> get() = layers.ifEmpty { listOf(Layer.DEFAULT) }

/** The layer things go on when they name no known layer: the bottom one. */
val PageContent.bottomLayerId: Long get() = layerList.first().id

private fun PageContent.known(id: Long): Long = if (layerList.any { it.id == id }) id else bottomLayerId

fun PageContent.strokeLayer(index: Int): Long = known(strokeLayers.getOrNull(index) ?: bottomLayerId)
fun PageContent.textLayer(id: Long): Long = known(textLayers[id.toString()] ?: bottomLayerId)

fun PageContent.layer(id: Long): Layer? = layerList.firstOrNull { it.id == id }
fun PageContent.isShown(layerId: Long): Boolean = layer(known(layerId))?.hidden != true
fun PageContent.isEditable(layerId: Long): Boolean = layer(known(layerId))?.let { !it.hidden && !it.locked } ?: true

/** The layer an item is on (photos have none). */
fun PageContent.layerOf(ref: ItemRef): Long? = when (ref) {
    is ItemRef.Stroke -> strokeLayer(ref.index)
    is ItemRef.Text -> textLayer(ref.id)
    is ItemRef.Measure -> measurements.firstOrNull { it.id == ref.id }?.layer?.let(::known)
    is ItemRef.Shape -> shapes.firstOrNull { it.id == ref.id }?.layer?.let(::known)
    is ItemRef.Image -> null
}

/** Whether an item can be picked, moved or erased: its layer is visible and not locked. */
fun PageContent.canEdit(ref: ItemRef): Boolean = when (ref) {
    is ItemRef.Image -> !photosHidden && !photosLocked
    else -> layerOf(ref)?.let(::isEditable) ?: false
}

/**
 * What is drawn: only shown layers (and photos unless hidden), each kind of item ordered by its
 * layer, bottom first.
 */
fun PageContent.renderView(): PageContent {
    val order = layerList.mapIndexed { i, l -> l.id to i }.toMap()
    fun rank(id: Long) = order[known(id)] ?: 0
    val strokesShown = strokes.indices.filter { isShown(strokeLayer(it)) }.sortedBy { rank(strokeLayer(it)) }
    return copy(
        strokes = strokesShown.map { strokes[it] },
        strokeLayers = strokesShown.map { strokeLayer(it) },
        texts = texts.filter { isShown(textLayer(it.id)) }.sortedBy { rank(textLayer(it.id)) },
        measurements = measurements.filter { isShown(it.layer) }.sortedBy { rank(it.layer) },
        shapes = shapes.filter { isShown(it.layer) }.sortedBy { rank(it.layer) },
        images = if (photosHidden) emptyList() else images
    )
}

/** How many items are on layer [id]. */
fun PageContent.countOn(id: Long): Int =
    strokes.indices.count { strokeLayer(it) == id } + texts.count { textLayer(it.id) == id } +
        measurements.count { known(it.layer) == id } + shapes.count { known(it.layer) == id }

/** The page with a stroke added on [layerId]. */
fun PageContent.plusStroke(stroke: DrawStroke, layerId: Long): PageContent =
    copy(strokes = strokes + stroke, strokeLayers = strokes.indices.map { strokeLayer(it) } + layerId)

/** The page with a text added on [layerId], looking like [look]. */
fun PageContent.plusText(item: TextItem, layerId: Long, look: TextLook = TextLook()): PageContent =
    copy(texts = texts + item, textLayers = textLayers + (item.id.toString() to layerId)).withTextLook(item.id, look)

/** The page without the strokes at [indices] (their layers go with them). */
fun PageContent.minusStrokes(indices: Set<Int>): PageContent {
    val keep = strokes.indices.filter { it !in indices }
    return copy(strokes = keep.map { strokes[it] }, strokeLayers = keep.map { strokeLayer(it) })
}

/** The page with layer [id] and everything on it removed (the last layer can't go). */
fun PageContent.removeLayer(id: Long): PageContent {
    if (layerList.size <= 1 || layerList.none { it.id == id }) return this
    val goneStrokes = strokes.indices.filter { strokeLayer(it) == id }.toSet()
    val rest = minusStrokes(goneStrokes)
    return rest.copy(
        texts = rest.texts.filterNot { textLayer(it.id) == id },
        textLayers = rest.textLayers.filterValues { it != id },
        textLooks = rest.textLooks.filterKeys { k -> k.toLongOrNull()?.let { textLayer(it) } != id },
        measurements = rest.measurements.filterNot { known(it.layer) == id },
        shapes = rest.shapes.filterNot { known(it.layer) == id },
        layers = layerList.filterNot { it.id == id }
    )
}
