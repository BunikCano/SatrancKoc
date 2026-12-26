package com.satranckoc.app

data class OpeningTrap(
    val name: String,
    val moves: List<String>,
    val nextSuggestedUci: String,
    val isGambit: Boolean,
    val isTrap: Boolean,
    val noteTr: String
)

object OpeningsDb {

    private val database: List<OpeningTrap> = listOf(
        // --- GAMBİTLER ---
        OpeningTrap(
            name = "Kral Gambiti",
            moves = listOf("e2e4", "e7e5"),
            nextSuggestedUci = "f2f4",
            isGambit = true,
            isTrap = false,
            noteTr = "Piyon feda edip f dikeyini açarak hızlı şah saldırısı başlatır."
        ),
        OpeningTrap(
            name = "Vezir Gambiti",
            moves = listOf("d2d4", "d7d5"),
            nextSuggestedUci = "c2c4",
            isGambit = true,
            isTrap = false,
            noteTr = "Rakibin merkez piyonunu saptırıp merkez kontrolünü ele geçirir."
        ),
        OpeningTrap(
            name = "Smith-Morra Gambiti",
            moves = listOf("e2e4", "c7c5", "d2d4", "c5d4"),
            nextSuggestedUci = "c2c3",
            isGambit = true,
            isTrap = false,
            noteTr = "Sicilya'ya karşı piyon feda edip çok hızlı gelişim ve baskı kurar."
        ),
        OpeningTrap(
            name = "Evans Gambiti",
            moves = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5"),
            nextSuggestedUci = "b2b4",
            isGambit = true,
            isTrap = false,
            noteTr = "Fili rahatsız ederek tempo kazanır, merkezi güçlüce kurar."
        ),
        OpeningTrap(
            name = "İskoç Gambiti",
            moves = listOf("e2e4", "e7e5", "g1f3", "b8c6", "d2d4", "e5d4"),
            nextSuggestedUci = "f1c4",
            isGambit = true,
            isTrap = false,
            noteTr = "Piyonu hemen geri almak yerine f7 karesine baskıyı artırır."
        ),
        OpeningTrap(
            name = "Viyana Gambiti",
            moves = listOf("e2e4", "e7e5", "b1c3", "g8f6"),
            nextSuggestedUci = "f2f4",
            isGambit = true,
            isTrap = false,
            noteTr = "Merkezi açıp hızlı şah kanadı saldırısı için zemin hazırlar."
        ),
        OpeningTrap(
            name = "Danimarka Gambiti",
            moves = listOf("e2e4", "e7e5", "d2d4", "e5d4"),
            nextSuggestedUci = "c2c3",
            isGambit = true,
            isTrap = false,
            noteTr = "Çift piyon fedasıyla iki fili birden rakip şaha nişanlar."
        ),
        OpeningTrap(
            name = "Stafford Gambiti",
            moves = listOf("e2e4", "e7e5", "g1f3", "g8f6", "f3e5"),
            nextSuggestedUci = "b8c6",
            isGambit = true,
            isTrap = true,
            noteTr = "Tehlikeli ve tuzaklı bir Siyah gambit; rakip dikkatsizse hızlı mat gelir."
        ),
        OpeningTrap(
            name = "Englund Gambiti",
            moves = listOf("d2d4"),
            nextSuggestedUci = "e7e5",
            isGambit = true,
            isTrap = true,
            noteTr = "d4'e karşı sürpriz feda; yıldırım maçlarında pratik tuzaklar taşır."
        ),
        OpeningTrap(
            name = "Benko Gambiti",
            moves = listOf("d2d4", "g8f6", "c2c4", "c7c5", "d4d5"),
            nextSuggestedUci = "b7b5",
            isGambit = true,
            isTrap = false,
            noteTr = "Vezir kanadında kalıcı açık hatlar ve uzun vadeli baskı sağlar."
        ),
        OpeningTrap(
            name = "Budapest Gambiti",
            moves = listOf("d2d4", "g8f6", "c2c4"),
            nextSuggestedUci = "e7e5",
            isGambit = true,
            isTrap = true,
            noteTr = "Aktif taş oyunu ve erken taktik fırsatlar arayan keskin Siyah gambiti."
        ),
        // --- TUZAKLAR ---
        OpeningTrap(
            name = "Kızarmış Ciğer Saldırısı",
            moves = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6"),
            nextSuggestedUci = "f3g5",
            isGambit = false,
            isTrap = true,
            noteTr = "Zayıf f7 karesini At ve Fil ile hedef alarak rakibi hataya zorlar."
        ),
        OpeningTrap(
            name = "Legal Matı Fırsatı",
            moves = listOf("e2e4", "e7e5", "g1f3", "d7d6", "f1c4", "c8g4", "b1c3", "g7g6"),
            nextSuggestedUci = "f3e5",
            isGambit = true,
            isTrap = true,
            noteTr = "Rakip veziri alırsa f7 ve d5 üzerinden zorunlu mat ağı oluşur!"
        ),
        OpeningTrap(
            name = "Çoban Matı Savunması",
            moves = listOf("e2e4", "e7e5", "d1h5", "b8c6", "f1c4"),
            nextSuggestedUci = "g7g6",
            isGambit = false,
            isTrap = true,
            noteTr = "f7 mat tehdidini durdururken rakip veziri tempoyla geri kovar."
        ),
        OpeningTrap(
            name = "Çoban Matı Tuzağı",
            moves = listOf("e2e4", "e7e5", "f1c4", "b8c6"),
            nextSuggestedUci = "d1h5",
            isGambit = false,
            isTrap = true,
            noteTr = "Rakip f7'yi korumazsa hızlı mat; ama dikkatli savunmaya karşı tempo kaybettirir."
        ),
        OpeningTrap(
            name = "Karakan Boğmaca Tuzağı",
            moves = listOf("e2e4", "c7c6", "d2d4", "d7d5", "b1c3", "d5e4", "c3e4", "b8d7", "d1e2"),
            nextSuggestedUci = "g8f6",
            isGambit = false,
            isTrap = true,
            noteTr = "Dikkat! e2'deki vezir açmazı yüzünden Ad6+ boğmaca matı tehlikesi var."
        ),
        OpeningTrap(
            name = "İtalyan — Blackburn Tuzağı",
            moves = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4"),
            nextSuggestedUci = "c6d4",
            isGambit = false,
            isTrap = true,
            noteTr = "Rakip e5'i bedava sanıp alırsa Vg5 ile g2 ve e5'e çifte baskı gelir."
        ),
        OpeningTrap(
            name = "Vezir Gambiti Fil Tuzağı",
            moves = listOf("d2d4", "d7d5", "c2c4", "e7e6", "b1c3", "g8f6", "c1g5", "b8d7", "c4d5", "e6d5", "c3d5"),
            nextSuggestedUci = "f6d5",
            isGambit = false,
            isTrap = true,
            noteTr = "Ünlü tuzak! Rakip veziri alırsa Fb4+ ile vezir geri kazanılıp taş öne geçilir."
        )
    )

    fun findSuggestions(
        playedUciMoves: List<String>,
        wantGambits: Boolean,
        wantTraps: Boolean
    ): List<OpeningTrap> {
        return database.filter { entry ->
            entry.moves == playedUciMoves &&
                ((wantGambits && entry.isGambit) || (wantTraps && entry.isTrap))
        }
    }

    fun detectOpeningName(playedUciMoves: List<String>): String? {
        if (playedUciMoves.isEmpty()) return null
        return when {
            playedUciMoves.take(6) == listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5") -> "İtalyan Oyunu (Giuoco Piano)"
            playedUciMoves.take(6) == listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6") -> "İki At Savunması"
            playedUciMoves.take(5) == listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5") -> "İspanyol Açılışı (Ruy Lopez)"
            playedUciMoves.take(3) == listOf("e2e4", "e7e5", "f2f4") -> "Kral Gambiti"
            playedUciMoves.take(3) == listOf("d2d4", "d7d5", "c2c4") -> "Vezir Gambiti"
            playedUciMoves.take(2) == listOf("e2e4", "c7c5") -> "Sicilya Savunması"
            playedUciMoves.take(2) == listOf("e2e4", "e7e6") -> "Fransız Savunması"
            playedUciMoves.take(2) == listOf("e2e4", "c7c6") -> "Caro-Kann Savunması"
            playedUciMoves.take(2) == listOf("e2e4", "d7d5") -> "İskandinav Savunması"
            playedUciMoves.take(2) == listOf("e2e4", "e7e5") -> "Açık Oyun"
            playedUciMoves.take(1) == listOf("d2d4") -> "d4 Açılışı"
            playedUciMoves.take(1) == listOf("e2e4") -> "e4 Açılışı"
            else -> null
        }
    }
}
