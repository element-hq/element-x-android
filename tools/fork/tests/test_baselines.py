import io
import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import baselines


class BaselinesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        for key in ["HOSTS", "UPDATES"]:
            change = patch.object(baselines, key, self.root / key)
            change.start()
            self.addCleanup(change.stop)

    def test_compare_to_shipped_tree_and_count_removals(self):
        with patch.object(subprocess, "check_output") as run:
            run.return_value = (b"fork/src/androidMain/kotlin/Main.kt\0docs/example.md\0.github/workflows/a.yml\0"
                                b"fork/src/androidMain/res/strings.xml\0gradle/libs.versions.toml\0app/Foo.kt\0")
            self.assertEqual(baselines.native_changes("tag"), [
                "fork/src/androidMain/res/strings.xml", "gradle/libs.versions.toml", "app/Foo.kt",
            ])
            run.assert_called_once_with(["git", "diff", "--no-renames", "--name-only", "-z", "tag", "HEAD"])

    def test_restore_stops_at_native_boundary(self):
        releases = [{"tagName": f"nightly-100000000{i}"} for i in range(3)]
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as archive:
            archive.writestr("android.manifest", "H\tbuild")
            archive.writestr("android.libraries", "lib")
        with patch.object(subprocess, "check_output", side_effect=[json.dumps(releases), data.getvalue()]), \
                patch.object(baselines, "native_changes", side_effect=[[], ["app/build.gradle.kts"]]):
            baselines.restore()
        self.assertEqual([p.name for p in baselines.HOSTS.iterdir()], ["1000000002"])
        self.assertEqual((baselines.HOSTS / "1000000002/android.libraries").read_text(), "lib")

    def test_no_native_or_incompatible_current_release_fails(self):
        with patch.object(subprocess, "check_output", return_value="[]"), self.assertRaisesRegex(SystemExit, "No native"):
            baselines.restore()
        with patch.object(subprocess, "check_output", return_value='[{"tagName":"nightly-1000000001"}]'), \
                patch.object(baselines, "native_changes", return_value=["app/Foo.kt"]), self.assertRaisesRegex(SystemExit, "Native build required"):
            baselines.restore()

    def test_duplicate_hosts_share_one_patch_but_missing_build_is_an_error(self):
        for name, build in [("1", "same"), ("2", "same"), ("3", "different")]:
            folder = baselines.HOSTS / name
            folder.mkdir(parents=True)
            (folder / "android.manifest").write_text(f"H\t{build}\n")
        for name in ["1", "3"]:
            with self.assertRaisesRegex(SystemExit, "Missing updates"):
                baselines.verify()
            (baselines.UPDATES / name).mkdir(parents=True)
            (baselines.UPDATES / name / "android.ovd").write_bytes(b"patch")
        baselines.verify()
