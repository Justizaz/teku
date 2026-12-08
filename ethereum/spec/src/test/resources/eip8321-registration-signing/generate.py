#!/usr/bin/env python3
"""Generate registration signing vectors with py_ecc 8.0.0 (pip install py_ecc==8.0.0).

SSZ roots are computed directly from the two 32-byte chunks of each container,
using hashlib SHA-256. No Teku code or output is used as input.
"""
import hashlib
import json
from pathlib import Path
from py_ecc.bls import G2ProofOfPossession as bls

secret = 42
index = 1
commitment = bytes(range(32))
genesis_root = bytes(range(32, 64))
genesis_version = bytes.fromhex("00000001")
current_version = bytes.fromhex("aabbccdd")
domain_type = bytes.fromhex("11000000")
sha = lambda value: hashlib.sha256(value).digest()
assert sha(b"abc").hex() == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
assert bls.SkToPk(1).hex() == (
    "97f1d3a73197d7942695638c4fa9ac0fc3688c4f9774b905a14e3a3f171bac5"
    "86c55e83ff97a1aeffb3af00adb22c6bb"
)
message_root = sha(index.to_bytes(8, "little") + bytes(24) + commitment)

def vector(version, domain=domain_type):
    fork_data_root = sha(version + bytes(28) + genesis_root)
    signing_domain = domain + fork_data_root[:28]
    signing_root = sha(message_root + signing_domain)
    signature = bls.Sign(secret, signing_root)
    assert bls.Verify(bls.SkToPk(secret), signing_root, signature)
    return {"fork_data_root": fork_data_root.hex(), "domain": signing_domain.hex(),
            "signing_root": signing_root.hex(), "signature": signature.hex()}

result = {"secret_key": secret, "validator_index": index, "commitment": commitment.hex(),
          "genesis_validators_root": genesis_root.hex(), "genesis_fork_version": genesis_version.hex(),
          "current_fork_version": current_version.hex(), "public_key": bls.SkToPk(secret).hex(),
          "message_root": message_root.hex(), "genesis": vector(genesis_version),
          "current": vector(current_version), "old_domain": vector(genesis_version, bytes.fromhex("0f000000"))}
for variant in ("current", "old_domain"):
    assert not bls.Verify(bytes.fromhex(result["public_key"]),
                          bytes.fromhex(result["genesis"]["signing_root"]),
                          bytes.fromhex(result[variant]["signature"]))
Path(__file__).with_name("vectors.json").write_text(json.dumps(result, indent=2) + "\n")