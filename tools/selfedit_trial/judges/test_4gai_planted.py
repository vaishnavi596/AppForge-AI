"""Judge (never shown to the AI) for the two planted faults."""
import os, sys, unittest
sys.path.insert(0, os.path.join(os.getcwd(), "src"))
class Planted(unittest.TestCase):
    def test_desk_wins_losses(self):
        import v3_server_desk as d
        s = d.report_line({"day": "24Dec", "trades": 40, "wins": 26, "losses": 14, "stop": 7, "target": 5, "pnl": 647, "net": 647})
        self.assertIn("जीते 26 • हारे 14", s, "server desk line: " + s)
    def test_crypto_price_decimals(self):
        import crypto_page as c
        self.assertEqual(c._px(61.234), "61.234"); self.assertEqual(c._px(123.456), "123.46"); self.assertEqual(c._px(0.123456), "0.12346")
if __name__ == "__main__": unittest.main()
