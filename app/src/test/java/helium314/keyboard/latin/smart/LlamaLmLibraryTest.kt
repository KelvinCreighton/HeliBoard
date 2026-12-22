// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smart

import helium314.keyboard.latin.smartcorrect.LlamaLm
import kotlin.test.Test
import kotlin.test.assertEquals

/** Loading a library with instructions the CPU lacks crashes the keyboard, so the choice must be right. */
class LlamaLmLibraryTest {
    private val base = "fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics"
    private val dotprod = "$base fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp"
    private fun cpu(vararg features: String) =
        features.withIndex().joinToString("\n") { (i, f) -> "processor\t: $i\nFeatures\t: $f\nCPU part\t: 0xd44\n" }

    @Test fun recentPhone() = assertEquals(listOf("smartlm_i8mm", "smartlm_dotprod", "smartlm"), LlamaLm.libraryNames(cpu("$dotprod i8mm bf16")))
    @Test fun noI8mm() = assertEquals(listOf("smartlm_dotprod", "smartlm"), LlamaLm.libraryNames(cpu(dotprod, dotprod)))
    @Test fun oldPhone() = assertEquals(listOf("smartlm"), LlamaLm.libraryNames(cpu(base)))
    @Test fun allCoresNeedIt() = assertEquals(listOf("smartlm_dotprod", "smartlm"), LlamaLm.libraryNames(cpu("$dotprod i8mm", dotprod)))
    @Test fun unknownCpu() = listOf("", "flags\t\t: fpu avx2 i8mm asimddp").forEach { assertEquals(listOf("smartlm"), LlamaLm.libraryNames(it)) }
}
