import os
import ssl
import tempfile
import unittest
from pathlib import Path

from cryptography import x509
from cryptography.x509.oid import ExtendedKeyUsageOID

from orion_federation_tls_provisioning import (
    CERTIFICATE_RELATIVE_PATH,
    PRIVATE_KEY_RELATIVE_PATH,
    load_local_tls_server_context,
    provision_local_tls_identity,
)


class FederationTlsProvisioningTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name) / "orion-data"

    def tearDown(self):
        self.temp.cleanup()

    def test_provisions_loopback_leaf_certificate_and_private_key_permissions(self):
        result = provision_local_tls_identity(self.root)
        cert_path = Path(result["certificate_path"])
        key_path = Path(result["private_key_path"])
        self.assertEqual(key_path.stat().st_mode & 0o777, 0o600)
        self.assertEqual(cert_path.stat().st_mode & 0o777, 0o644)
        cert = x509.load_pem_x509_certificate(cert_path.read_bytes())
        san = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
        self.assertEqual(set(san.get_values_for_type(x509.DNSName)), {"localhost"})
        self.assertEqual(
            {str(value) for value in san.get_values_for_type(x509.IPAddress)},
            {"127.0.0.1", "::1"},
        )
        eku = cert.extensions.get_extension_for_class(x509.ExtendedKeyUsage).value
        self.assertIn(ExtendedKeyUsageOID.SERVER_AUTH, eku)
        self.assertEqual(len(result["certificate_sha256"]), 64)

    def test_loads_tls_server_context_with_tls12_minimum(self):
        provision_local_tls_identity(self.root)
        context = load_local_tls_server_context(self.root)
        self.assertEqual(context.protocol, ssl.PROTOCOL_TLS_SERVER)
        self.assertGreaterEqual(context.minimum_version, ssl.TLSVersion.TLSv1_2)

    def test_refuses_implicit_overwrite_or_rotation(self):
        provision_local_tls_identity(self.root)
        with self.assertRaises(FileExistsError):
            provision_local_tls_identity(self.root)

    def test_refuses_symlinked_certificate_directory(self):
        self.root.mkdir(parents=True)
        outside = Path(self.temp.name) / "outside"
        outside.mkdir()
        (self.root / "data").symlink_to(outside, target_is_directory=True)
        with self.assertRaises(PermissionError):
            provision_local_tls_identity(self.root)

    def test_refuses_private_key_with_group_or_world_permissions(self):
        result = provision_local_tls_identity(self.root)
        key_path = Path(result["private_key_path"])
        os.chmod(key_path, 0o640)
        with self.assertRaises(PermissionError):
            load_local_tls_server_context(self.root)


if __name__ == "__main__":
    unittest.main()
