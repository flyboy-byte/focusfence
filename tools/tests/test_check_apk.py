import pathlib
import struct
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import check_apk  # noqa: E402


def apk(*ids):
    pairs = b"".join(struct.pack("<QI", 4 + 5, i) + b"hello" for i in ids)
    size = len(pairs) + 24
    block = struct.pack("<Q", size) + pairs + struct.pack("<Q", size) + check_apk.MAGIC if ids else b""
    body = b"files" * 10 + block
    return body + b"PK\x01\x02" + b"PK\x05\x06" + struct.pack("<HHHHIIH", 0, 0, 0, 0, 4, len(body), 0)


class CheckApk(unittest.TestCase):
    def test_signatures_and_padding_pass(self):
        self.assertEqual([0x7109871A, check_apk.PADDING], check_apk.block_ids(apk(0x7109871A, check_apk.PADDING)))
        self.assertEqual([], check_apk.problems(apk(0x7109871A, 0xF05368C0, check_apk.PADDING)))

    def test_dependency_metadata_and_unknown_blocks_fail(self):
        self.assertIn("only by Google", check_apk.problems(apk(0x7109871A, 0x504B4453))[0])
        self.assertIn("unknown", check_apk.problems(apk(0x7109871A, 0x12345678))[0])

    def test_an_unsigned_apk_fails(self):
        self.assertEqual(["no v2 or v3 signature"], check_apk.problems(apk()))


if __name__ == "__main__":
    unittest.main()
