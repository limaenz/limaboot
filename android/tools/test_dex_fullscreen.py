import unittest
from dex_fullscreen import focused_task

APP = "br.dev.estacao"
DUMP = """  Display: mDisplayId=42 (organized)
    init=1920x1080 cur=1920x1080 app=1920x1080
  mCurrentFocus=Window{abcdef u0 br.dev.estacao/.MainActivity}
    * Task{abc #123 type=standard A=123:br.dev.estacao U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
      bounds=[0,0][1920,1080]
"""


class PlacementTest(unittest.TestCase):
    def test_fullscreen_requires_no_caption_and_exact_size(self):
        self.assertEqual(focused_task(DUMP, APP), (42, 123, "fullscreen", True))
        caption = DUMP.replace("      bounds", "      1 LocalInsetsSources\n        InsetsSource id=42 type=captionBar\n      bounds")
        for dump in (caption, DUMP.replace("[0,0]", "[0,40]"), DUMP.replace("fullscreen", "freeform")):
            self.assertFalse(focused_task(dump, APP)[3])

    def test_skip_phone_wrong_app_multiple_windows_and_portrait(self):
        for dump in (DUMP.replace("Id=42", "Id=0"), DUMP.replace(APP, "other", 1),
                     DUMP + DUMP, DUMP.replace("1920x1080", "1080x1920")):
            with self.assertRaises(ValueError):
                focused_task(dump, APP)
