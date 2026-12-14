package app.folio.recommend

/**
 * Hand-picked shelves for readers of modern fantasy, war epics and nature poetry: the free,
 * public-domain books those genres grew from. Ids are Project Gutenberg numbers; any missing
 * from the installed catalog are skipped.
 */
data class CuratedShelf(val title: String, val subtitle: String, val ids: List<Int>)

object CuratedShelves {
    val all = listOf(
        CuratedShelf(
            "Fantasy Before It Had a Name",
            "Gods, swords and other worlds",
            listOf(
                67090, // The Worm Ouroboros (Eddison)
                61077, // The King of Elfland's Daughter (Dunsany)
                68061, // Lud-in-the-Mist (Mirrlees)
                325, // Phantastes (MacDonald)
                42243, // The Hour of the Dragon (Howard, Conan)
                169, // The Well at the World's End (Morris)
                8395, // The Gods of Pegana (Dunsany)
                1640, // Lilith (MacDonald)
                42259, // The People of the Black Circle (Howard, Conan)
                79925, // The Ship of Ishtar (Merritt)
                10662, // The Night Land (Hodgson)
                16328, // Beowulf
                1251, // Le Morte d'Arthur, vol. 1
                5160, // The Mabinogion
                1152, // The Story of the Volsungs
            ),
        ),
        CuratedShelf(
            "War, Empire & Strategy",
            "For readers of The Poppy War",
            listOf(
                77416, // Romance of the Three Kingdoms, vol. 1
                132, // The Art of War
                6130, // The Iliad
                1290, // Salammbô
                15474, // The Mahabharata, vol. 1
                228, // The Aeneid
                2600, // War and Peace
                1232, // The Prince
                3330, // The Analects
                2680, // Meditations
                66057, // The Tale of Genji
                5186, // Kalevala
            ),
        ),
        CuratedShelf(
            "Attention Is Devotion",
            "For readers of Mary Oliver",
            listOf(
                7164, // Gitanjali (Tagore)
                58585, // The Prophet (Gibran)
                45159, // The Persian Mystics: Rumi
                205, // Walden (Thoreau)
                12242, // Poems by Emily Dickinson
                1322, // Leaves of Grass (Whitman)
                29433, // Nature (Emerson)
                32540, // My First Summer in the Sierra (Muir)
                22403, // Poems of Gerard Manley Hopkins
                6524, // Stray Birds (Tagore)
                9622, // Lyrical Ballads (Wordsworth)
                216, // Tao Te Ching
                4203, // Wake-Robin (Burroughs)
            ),
        ),
    )
}
