package br.com.projetocamera.photo

import br.com.projetocamera.color.LookAdjust
import br.com.projetocamera.color.LookCatalog
import br.com.projetocamera.ui.UiText
import br.com.projetocamera.ui.br
import kotlin.math.roundToInt

/** The output choices are not edits: history and copy/paste keep the current ones (P2.2, P2.4). */
fun DevelopSettings.withOutputsOf(o: DevelopSettings) = copy(
    outJpegP3 = o.outJpegP3, outUltraHdr = o.outUltraHdr, outTiffLog = o.outTiffLog, outJpegLog = o.outJpegLog,
    outTiffLook = o.outTiffLook, tiffSpace = o.tiffSpace, outDngCopy = o.outDngCopy, export = o.export,
)

/** Only what the user edits, outputs at their defaults: equal edits compare equal. */
fun DevelopSettings.edits(): DevelopSettings = withOutputsOf(DevelopSettings())

/** Groups for "Copiar ajustes" / "Colar ajustes" and "Sincronizar com o lote" (P2.4). */
enum class AdjustGroup(val label: Int) {
    EXPOSURE(R.string.grp_exposure), WHITE_BALANCE(R.string.grp_wb), LOOK(R.string.grp_look), STACK(R.string.grp_stack),
    ADJUST(R.string.grp_adjust), DETAIL(R.string.grp_detail), MODE(R.string.grp_mode), GEOMETRY(R.string.grp_geometry);

    fun copy(target: DevelopSettings, from: DevelopSettings): DevelopSettings = when (this) {
        EXPOSURE -> target.copy(ev = from.ev)
        WHITE_BALANCE -> target.copy(kelvin = from.kelvin, tint = from.tint, picked = from.picked)
        LOOK -> target.copy(lookId = from.lookId, intensity = from.intensity, gamma = from.gamma)
        STACK -> target.copy(stack = from.stack)
        ADJUST -> target.copy(adjust = from.adjust)
        DETAIL -> target.copy(sharpen = from.sharpen, noise = from.noise)
        MODE -> target.copy(mode = from.mode, recover = from.recover)
        GEOMETRY -> target.copy(crop = from.crop, rotation = from.rotation, flip = from.flip)
    }

    companion object {
        /** What "Copiar ajustes" offers ticked: look, stack, adjustments and exposure (P2.4). */
        val DEFAULT_COPY = setOf(LOOK, STACK, ADJUST, EXPOSURE)
        /** "Sincronizar com o lote": everything except each photo's own white balance. */
        val SYNC = entries.toSet() - WHITE_BALANCE

        fun apply(target: DevelopSettings, from: DevelopSettings, groups: Set<AdjustGroup>): DevelopSettings =
            groups.fold(target) { acc, g -> g.copy(acc, from) }
    }
}

/** Readable name of one step of the history ("Exposição +0,3 EV", "Look CORINGA 70%"). */
object EditLabels {
    private fun signed(v: Double, d: Int) = (if (v > 0) "+" else "") + v.br(d)

    fun describe(old: DevelopSettings, new: DevelopSettings): UiText {
        val steps = ArrayList<UiText>()
        if (old.ev != new.ev) steps += UiText.of(R.string.hist_ev, signed(new.ev, 1))
        if (old.kelvin != new.kelvin || old.tint != new.tint || old.picked != new.picked) steps += UiText.of(R.string.hist_wb)
        if (old.lookId != new.lookId || old.intensity != new.intensity) steps += UiText.of(R.string.hist_look, LookCatalog.byId(new.lookId).nome, (new.intensity * 100).roundToInt())
        if (old.gamma != new.gamma) steps += UiText.of(R.string.hist_gamma, new.gamma.br(1))
        if (old.stack != new.stack) steps += UiText.of(R.string.hist_luts, new.stack.size)
        if (old.adjust != new.adjust) steps += adjustLabel(old.adjust, new.adjust)
        if (old.sharpen != new.sharpen) steps += UiText.of(R.string.hist_sharpen, (new.sharpen * 100).roundToInt())
        if (old.noise != new.noise) steps += UiText.of(R.string.hist_noise, (new.noise * 100).roundToInt())
        if (old.crop != new.crop) steps += UiText.of(R.string.hist_crop)
        if (old.rotation != new.rotation) steps += UiText.of(R.string.hist_rotate)
        if (old.flip != new.flip) steps += UiText.of(R.string.hist_flip)
        if (old.mode != new.mode) steps += UiText.of(if (new.mode == PhotoMode.DIRECT) R.string.hist_mode_direct else R.string.hist_mode_log)
        if (old.recover != new.recover) steps += UiText.of(R.string.hist_recover, ((new.recover ?: 0.0) * 100).roundToInt())
        return when (steps.size) {
            0 -> UiText.of(R.string.hist_other)
            1 -> steps[0]
            else -> UiText.of(R.string.hist_many, steps.size)
        }
    }

    private fun adjustLabel(o: LookAdjust, n: LookAdjust): UiText = when {
        o.sat != n.sat -> UiText.of(R.string.hist_adj_sat, "×" + n.sat.br(2))
        o.contrast != n.contrast -> UiText.of(R.string.hist_adj_contrast, "×" + n.contrast.br(2))
        o.warm != n.warm -> UiText.of(R.string.hist_temp, signed(n.warm, 0))
        o.tint != n.tint -> UiText.of(R.string.hist_tint, signed(n.tint, 3))
        else -> UiText.of(R.string.hist_adjust)
    }
}
