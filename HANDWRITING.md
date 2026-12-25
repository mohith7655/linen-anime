# Auto-Beautify evaluation

The editor keeps pending strokes per page until a recognition pass completes. A new pen-down cancels the pass. The next pause retries the unfinished strokes. A page edit during recognition invalidates the old result. While **Convert as I write** is off, nothing is read, and ink from that time stays ink until **Beautify this page** is used.

## How handwriting is read

- **Rows** follow the pen, which goes on to the right along a row and jumps back to start the next. Rows that climb, sag or run into each other stay apart. A word that is added later stays where it is written. Only when it stands right behind another word, it is made level with it, and the space between them is evened out a little.
- **Four readings.** A row is read as a whole four times: set upright, as it was written, evened out, and smoothed. All readings vote with their ranked choices, since ML Kit gives no scores for this model.
- **Two word lists** settle close calls between those choices: `res/raw/english_words.txt`, and `res/raw/casual_words.txt` with chat words, short forms, food and common first and last names. Both were written for this app. Letters may be drawn out, as in “yoo” or “heyyy”. A capital inside a word, as in “LaJolla”, means that two words ran together. The only words the lists add are those that look the same on paper, such as “dude” for “clucle”.
- **Words.** The strokes are divided between the words afterwards. A word ends at a wide gap and takes about as much room as its letters need. Each word keeps its own original strokes for selection and undo. Words of up to three letters get a closer look at the shapes of their letters.
- **Letters.** Whole words are read far better than single letters, but with a leaning towards common words: all four readings can say “you” when the last letter is a closed ring. So the letters are also read one by one, and a ring is no “u”. In words of up to three letters they win when they are clearly ahead. When it is close, the word stays and the app asks. In longer words, single letters go wrong too often: there the word list was right 50 times and the letters 4 times. But a word that not a single one of the four readings had in first place never counts as sure.
- **Numbers.** Many people write “1” as a plain bar, like “l” and “I”, and the reader leans towards words: it took “Chapter 1” for “Chapter/” and “Chapter 5” for “Chapters”. So the place counts too. Behind a word that people number, such as Chapter, Unit, Page or Day, a look-alike is a digit. A bar is “I” in front of a word like “am” or “think”, and otherwise “1”. A number that was read as part of the word before it is split off if it stands apart and is as tall as a number.
- **How sure.** ML Kit gives no percentages. They are worked out from the scores of all readings, and were fitted so that 90% means right nine times out of ten. Below 80%, the word gets a dashed line and the editor asks “Did you write …?” with the other readings to tap. Tapping the text shows them later, too. A picked or typed word is never read again.
- **Pauses.** A converted word can be finished for 45 seconds. New ink that starts next to its handwriting, or next to the typed word, is read together with it. Several signs together decide whether it finishes the word: how wide the gap is, whether the ink stands level with the word, how well both parts read as one word, and whether each of them is a word already. When in doubt, the ink starts a new word. A late dot or crossbar updates the word it stands on. The dot of a last “i” may stand up to 0.7 letter heights behind the word. When there are new letters nearby, small strokes belong to those. A full stop, comma, colon, “!” or “?” that is written after the pause goes to the end of the word, wherever the typed word ends by then. When the pause comes after the first stroke of a letter, that stroke stays ink until the rest of the letter is there, and is then read again with it. Manual spelling choices, erased text, typed text and moved words are left alone.

The approach draws on [Google's guidance on pre-context and stroke order](https://developers.google.com/ml-kit/vision/digital-ink-recognition/android#pre-context), [Sun et al. on pen gaps](https://uhra.herts.ac.uk/id/eprint/277/1/900883.pdf) and [Graves et al. on delayed marks and skew](https://archive.air.in.tum.de/Main/Publications/Graves2008b.pdf#page=3).

## English handwriting replay

A tablet emulator with Android 17 read handwriting from [UNIPEN Train-R01/V07](https://doi.org/10.5281/zenodo.1195803), categories 7 and 8: short lines of several words in mixed print and cursive, with complete word labels. Ambiguous stacked lines and complex punctuation were left out. Timestamps were reconstructed at 80 Hz with a 95 ms pen-lift interval. The traces are excluded from the APK and the repository.

Neat samples say little about real notes. So everything was also replayed in a **messy** and a **very messy** version, made from the original pen paths by a script: slanted, climbing, wavy, cramped or stretched, uneven in size, with cut corners, a trembling hand and misplaced dots. UNIPEN has no chat words. Those were put together from the letters of the same writers.

All tables show 13 writers whose samples were not used for tuning. A word or line is right when every letter and digit is, whatever the case. After a look at what went wrong in these samples, a few general rules were still changed, so this is not a perfectly untouched test.

### Words at random places

This was measured before the size rules under [Text sizing](#text-sizing) were changed. How words are read has stayed the same since.

827 words on 159 blank, ruled and squared pages: far away from earlier text, below it, right behind it or further along the same row. They vary in size, and each one is written after a pause. Then 439 chat phrases such as “yoo whats up” on 101 pages.

| Words at random places | Preview 5 | Now |
| --- | ---: | ---: |
| Read right | 77% | 86% |
| … as written | 82% | 88% |
| … messy | 80% | 90% |
| … very messy | 68% | 79% |
| … chat words only | 69% | 85% |
| Letters wrong | 10.2% | 5.1% |
| More than half a letter height too far left or right | 10.9% | 1.7% |
| More than half a letter height too high or low | 19.7% | 4.4% |
| Joined to a word that was there already | 31 | 5 |
| Placed over other text | 9 | 0 |
| Earlier text moved | 23 | 8 |
| Earlier text got another size | 68 | 40 |
| **Chat phrases**, all words right | 62% | 85% |
| Letters wrong in phrases | 5.0% | 1.8% |

“yoo” was read as “yoo” in 36 of 50 places, where it had been 3 of 52. “you” is right in all 103.

New words are more often misplaced in height when they stand right behind others, since they are made level with them. In a separate run with 1,000 pairs, a new word right behind another one was joined to it in 1.6% of cases, where it had been 22.7%. In return, the two halves of a word that a pause cut apart are joined a little less often, 96.0% instead of 97.6%.

In the real editor, 80 of these words were written with stylus events at the speed of the writers, on 10 pages and with pauses of 0.7 to 1.5 seconds. Every word was converted, and no stroke got lost. One word stood more than half a letter height off, and one made an earlier word larger. 63 words were read right. The app asked about 23, among them 12 of the 17 that were misread.

### Lines

Compared with the version before this work:

| Writing | Pause | Lines | Lines right, before | Lines right, now | Letters wrong, before | Letters wrong, now |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| As written | none | 117 | 83% | 90% | 2.7% | 1.5% |
| Messy | none | 117 | 68% | 82% | 4.9% | 3.0% |
| Very messy | none | 117 | 56% | 68% | 11.4% | 7.3% |
| As written | inside a word, goes on at the ink | 113 | 59% | 84% | 6.6% | 3.1% |
| Messy | inside a word, goes on at the ink | 113 | 47% | 81% | 10.6% | 3.4% |
| Very messy | inside a word, goes on at the ink | 113 | 35% | 65% | 16.3% | 9.2% |
| As written | inside a word, goes on at the typed letters | 113 | 17% | 81% | 16.4% | 3.3% |
| Messy | inside a word, goes on at the typed letters | 113 | 12% | 80% | 19.3% | 3.7% |
| Very messy | inside a word, goes on at the typed letters | 113 | 12% | 65% | 23.9% | 9.1% |

Lines with a pause leave out the four that cannot be cut inside a word. A full stop, comma or colon that was written after a pause joined its word as the right sign in 46 of 54 cases. Before, it never did.

### Whole pages

24 pages of each kind, with four or five rows. Share of letters read wrong, compared with the version before this work:

| Writing | All at once, before | now | Pause after every row, before | now | Pause after every word, before | now |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| As written | 3.8% | 1.3% | 2.7% | 1.3% | 9.6% | 2.0% |
| Messy | 8.2% | 2.6% | 4.1% | 2.7% | 10.6% | 4.5% |
| Very messy | 18.5% | 7.3% | 10.9% | 7.7% | 15.9% | 11.0% |

Whoever writes very untidily and pauses after every word gets words that are not all level, since each one stays where it was written. Rows that were written into each other can still touch as text, in 12 places on these 216 converted pages.

### How sure

What the percentages meant for the 769 words of the pages that were written in one go:

| Shown | Share of the words | Really right |
| --- | ---: | ---: |
| 95% and more | 63% | 98% |
| 90 to 94% | 12% | 93% |
| 80 to 89% | 6% | 96% |
| 60 to 79% | 6% | 55% |
| below 60% | 13% | 53% |

Below 80% the app asks. That covers 19% of the words and 69 of the 86 that were misread. Words at random places have less around them to go by. There the app asks about 20% of the words and phrases, among them 112 of the 179 that were misread.

### Numbers and look-alikes

UNIPEN categories 7 and 8 have hardly any digits, so digits had never been tested. For this, digits were drawn by a script in the usual ways of writing them, with the wobble, slant and speed of a hand, and put next to letters of the UNIPEN writers. No rule was tuned on the figures below, apart from two small corrections after the first run (“bum” and “Unit 11”) that changed three samples.

| Written | Pause after the row, before | now | Pause after every word, before | now |
| --- | ---: | ---: | ---: | ---: |
| Chapter 1, Chapter 2 | 105 of 140 | 138 | 101 of 140 | 139 |
| Other headings and numbers, such as “Unit 4” and “Page 14” | 119 of 140 | 136 | 113 of 140 | 138 |
| A digit by itself | 98 of 114 | 110 | | |
| Numbers with several digits | 67 of 68 | 67 | | |
| Phrases such as “add 2 cups” | 59 of 72 | 66 | 55 of 72 | 63 |
| Words that must not become numbers, such as “lessons” and “she is” | 170 of 176 | 170 | 92 of 100 | 93 |
| u and v in words | 91 of 96 | 91 | | |
| Other look-alike letters, such as “log” and “lag” | 122 of 132 | 122 | | |

The real lines and phrases of the replay above were read as well as before in all 15 combinations of samples and pauses: one more was right, and none got worse.

Some signs look the same on paper, and stay a guess: a bar by itself is “1”, “l” or “I”, and a round “v” is a “u”. A lone “o”, “s” or “g” is easily a digit. “Topic 5” with the 5 close to the word is still read as “Topics”, a “1” with a long flag as “7”, and the “6” of “6 and” as a “b”.

## Letters near drawings

Text recognition is the default in notebooks and single-page notes. The optional **Detect shapes** switch in Beautify options allows automatic attachments for clear boxes, closed ovals around substantial content and multi-stroke connectors. The lasso's **Recognize text** action always requests text only. Manually inserted shapes are unaffected.

In preview r2, four of five synthetic letter cases produced diagrams and a fifth was skipped. Since r3, each produces one text item with its original strokes, with shape detection both off and on. These cases cover a loop over text, a loop over ink, a two-stroke D, a vertical stem between frames and a large O.

A separate stress test in r3 enlarged the 117 held-out UNIPEN lines to 90 page units and placed a small pre-existing pen mark inside every sufficiently wide and tall stroke. This added marks to 78 lines. Before tightening the optional detector, it produced 30 unintended shapes on 25 lines. The revised detector produced zero on this replay. These results measure how the same samples behaved with synthetic interference.

## Text sizing

New text comes out about as large as it was written. The size of a word follows from how far its lines spread out around their middle and from its width, compared with the same word in the chosen font. Top and bottom edges say less, because one long loop would make a word look large.

Untidy writing varies in size without meaning to. So text that stands together gets one size, and only writing that is clearly larger or smaller gets its own. The limit is 1.25 times for eight letters and more, 1.3 times for four to seven, and 1.4 times for the shortest words. An untidy hand makes letters taller or wider by chance, but rarely both at once, so writing that is only one of them has to be further off. A word may differ 1.2 times as much from the words before it on its row. Text elsewhere on the page only counts when it is about as large anyway.

The first word of a text may be an odd one. So each new word is measured together with the words before it on its row, and they change along with it, as long as they are less than 45 seconds old and have not been touched. New writing that does not belong to them leaves them as they are.

Share of words whose text is no more than a quarter larger or smaller than they were written, on pages with five rows by each of the 13 writers:

| Page | Pause after every row, before | now | Pause after every word, before | now |
| --- | ---: | ---: | ---: | ---: |
| All rows alike | 89% | 99% | 93% | 96% |
| Every other row 1.3 times as large | 74% | 97% | | |
| Every other row 1.5 times as large | 66% | 97% | 67% | 97% |
| Large writing on every rule | 53% | 96% | 92% | 96% |
| Rows close together | 89% | 99% | | |
| Title 1.7 times as large | | | 51% | 96% |
| Small notes, 0.65 times as large, below other text | | | 55% | 95% |

After a pause behind every word, the words of 9 in 325 rows did not all get the same size. Before, it was 7.

Text is only as large as the distance between the rows allows: its tall letters may reach up to the row above. Where it only just does not fit, it keeps its size and the new row moves down instead, by up to a third of its text size. On ruled paper, a row that was written close to a rule stands on it, and two rows never share one. What was written halfway between two rules stays there. A new word begins where it was written. If it stands right behind other text and is less than about three quarters of a letter higher or lower, it goes on the same line. The further away it stands, the more level it has to be, down to a quarter of a letter. While the text before it still stands where it was written, the end of that handwriting counts too. A title that was made larger or smaller by hand does not change the size of the text below it.

**Size** is a bar from 14 to 100 page units for a capital letter. Rules are 56 units apart. While the bar moves, the text on the page grows and shrinks with it, and one Undo takes the whole change back. Titles stay larger than the rest. Each line begins where it was, and only moves down where it would run into the line above. New text gets the same size. **Match** goes back to text that is as large as it was written.

**Only some of the text** gets another size once it is selected, by tapping it with Select or with the lasso. The bar, **A−** and **A+** in the selection bar then change it alone, and so does its lower right corner. Its first line stays where it is, words behind it on the same line make room, and all other text keeps its size and place. **Default size** makes it as large as it was written again. The tests check changes to a single word and to several at once, including their gaps, line spacing, eraser masks, attached frames and undo.

## Verification and limits

The automated tests write with synthetic stylus strokes in the real editor. They cover converting switched on and off in several notes, pauses inside words, late dots, slant, adjacent rows, wide print, cursive, interruptions, page changes, erasure, alternative spellings, diagram attachments, taps outside open panels, new text next to earlier text, the question about unsure words, the size bar, moving text, lines and shapes with Select, and resizing only the selected text.

The quick palette opens when the pen rests on one spot for 0.4 seconds. It used to allow 12 dp of movement, which is a whole small letter: with the recorded timing of real writers, 6% of all strokes in small writing would have opened it, been lost, and could have changed the pen. Now the pen may move 5 dp, and it has to rest for 0.7 seconds right after another stroke. That leaves 3 of 8,292 strokes. With Select, a pen that rests on something picks it up instead, and the palette opens everywhere else.

This evaluation does not establish performance on physical Xiaomi stylus hardware. The messy samples are real handwriting made worse by a script, not notes by the people who will use the app. Linen reads English only. Names, single letters and words that run into each other are still misread most often. Individual strokes are never cut in half. Words joined by a single continuous stroke can therefore remain together. Use Undo to restore the original ink.
