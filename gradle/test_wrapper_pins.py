import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('wrapper_bootstrap', Path(__file__).with_name('bootstrap-wrapper.py'))
bootstrap = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bootstrap)


class WrapperPinTest(unittest.TestCase):
    def setUp(self):
        self.canonical = (Path(__file__).parent/'wrapper/gradle-wrapper.properties').read_text(encoding='ascii')

    def test_repository_distribution_and_hash_are_effective_unique_pins(self):
        self.assertEqual('8.8', bootstrap.pinned_version(self.canonical))
        self.assertEqual('8.8', bootstrap.pinned_version(self.canonical.replace('\n', '\r\n')))

    def test_shadowing_aliases_duplicates_and_continuations_are_refused(self):
        for rogue in (
            'distributionUrl=https://example.invalid/gradle.zip\n',
            ' distributionUrl : https://example.invalid/gradle.zip\n',
            r'distribution\u0055rl=https://example.invalid/gradle.zip' + '\n',
            'distributionSha256Sum=' + '0'*64 + '\n',
            'zipStorePath=wrapper/\\\n  distributionUrl=https://example.invalid/gradle.zip\n',
        ):
            with self.subTest(rogue=rogue), self.assertRaisesRegex(RuntimeError, 'Ambiguous'):
                bootstrap.pinned_version(self.canonical + rogue)

    def test_commented_or_wrong_sha_pin_is_not_accepted(self):
        for invalid in (self.canonical.replace('distributionSha256Sum=', '#distributionSha256Sum='),
                        self.canonical.replace(bootstrap.DISTRIBUTIONS['8.8'], '0'*64)):
            with self.assertRaisesRegex(RuntimeError, 'Changed/missing'):
                bootstrap.pinned_version(invalid)


if __name__ == '__main__':
    unittest.main()
