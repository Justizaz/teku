# EIP-8321 Implementation Decisions

This document records approved project decisions for the Gloas + Ethereum Keccak-256 variant of [EIP-8321](EIP-8321.md). Historical Teku commit `e78fc07bf75585bf74baa5219069ff17e4d268a6` is the behavioral and configuration baseline: preserve its previously interoperable behavior as closely as possible, adapting to Gloas and replacing only the EIP-specific BLAKE3 operations. Historical interoperability is not evidence that the new variant interoperates.

## Approved requirements and behavior

- EIP-8321 is a direct Gloas feature-fork successor, not a child of Heze. Supported paths are Gloas to Heze, Gloas to EIP-8321, or Gloas alone; reject configurations enabling both successors. Preserve existing Heze functionality and configurations. Do not copy Heze-specific ancestry, schemas or inactive fields.
- Preserve historical registration and validation, duplicate and pending handling, delayed activation, validator registry growth, registered and unregistered proposer behavior, and legacy BLS RANDAO fallback. Preserve gossip, operation pool, reorg handling, block selection, validator chain generation, storage and lifecycle, registration status and API behavior. Adapt integration to Gloas rather than redesigning valid consensus behavior. Document safety improvements separately and do not silently change valid consensus behavior.
- Preserve unrelated Teku hashing, SSZ hashing, BLS domains and signing behavior, and the legacy BLS RANDAO SHA-256/XOR path.

## Approved Keccak operations

Use Ethereum Keccak-256, not FIPS SHA3-256 or SHA-2, for the two EIP-specific operations. Reuse Teku's `Hash.keccak256` where appropriate. Both outputs are 32 bytes.

- Chain link: `Keccak256(ASCII("HASH_CHAIN_RANDAO") || preimage)`, exactly 17 prefix bytes followed by a raw 32-byte reveal/preimage, 49 bytes total. There is no index, length encoding or other prefix or domain separator.
- Mix update: `Keccak256(old_mix || reveal)`, exactly two raw 32-byte values in that order, 64 bytes total, without a prefix or additional encoding.

The chain prefix and registration signing domain are distinct. The prefix distinguishes the 49-byte chain input from the unprefixed 64-byte mix input; it does not guarantee separation from arbitrary other Keccak uses or prevent collisions. Preserve historical zero-value handling and registration signature validation, including domain type `0x11000000`, the genesis fork version and genesis validators root, using SSZ signing roots and BLS verification. Generate independent Keccak vectors; do not reuse historical BLAKE3 digest values.

## Approved SSZ schemas and upgrade

Preserve the inherited Gloas state and block-body layouts, without Heze's inactive fields. Append these EIP fields at zero-based positions:

| Container | Position | Field | SSZ schema |
|---|---:|---|---|
| `BeaconState` | 46 | `randao_commitments` | Progressive list of `Bytes32`, maximum `VALIDATOR_REGISTRY_LIMIT` |
| `BeaconState` | 47 | `pending_randao_commitments` | Progressive list of `PendingRandaoCommitment`, no explicit SSZ maximum |
| `BeaconBlockBody` | 13 | `hash_chain_reveal` | `Bytes32` |
| `BeaconBlockBody` | 14 | `randao_commitment_registrations` | Progressive list of `SignedRandaoCommitmentRegistration`, maximum `MAX_RANDAO_COMMITMENT_REGISTRATIONS` |

The ordered element schemas are:

- `PendingRandaoCommitment`: `validator_index: uint64`, `commitment: Bytes32`, `activation_epoch: uint64`.
- `RandaoCommitmentRegistration`: `validator_index: uint64`, `commitment: Bytes32`.
- `SignedRandaoCommitmentRegistration`: `message: RandaoCommitmentRegistration`, `signature: BLSSignature`.

A progressive list with a configured maximum is not an ordinary bounded SSZ list. These choices affect serialization and tree roots and deliberately retain the historical EIP-specific schemas instead of the original draft's ordinary lists.

The direct Gloas upgrade initializes one zero `Bytes32` commitment per existing validator and an empty pending list. Maintain validator-index alignment for new validators, preserve every applicable inherited Gloas state field, fork metadata and compatible transition-cache behavior. In particular, preserve `deposit_requests_start_index`, including its unset sentinel. Do not mechanically copy the Heze upgrade.

## Selected development-network baseline

The following is the selected baseline for a comparable shared Gloas + Keccak devnet, not a general production-network default:

| Setting | Value |
|---|---|
| Preset | `minimal` |
| Gloas activation epoch | `0` |
| EIP-8321 activation epoch | `1` |
| EIP-8321 fork version | `0xe8321038` |
| Heze activation | Disabled |
| `COMMITMENT_REGISTRATION_DELAY` | `3` epochs |
| `MAX_RANDAO_COMMITMENT_REGISTRATIONS` | `128` |

Use matching client configuration and a fresh genesis. The historical Heze-at-epoch-zero configuration must not be copied to this network. If the historical Heze/BLAKE3 network must coexist, participating teams must agree on a separate fork version.

The registration delay must be at least `MIN_SEED_LOOKAHEAD + 2`; retain the historical activation and duplicate-handling rules.

Gossip deduplication is node-local and only successfully validated messages may mark a validator as seen. Invalid signatures may be repeatedly verified; reorg and operation-pool handling must allow reinclusion. The pending queue is bounded by the registry size and, at one block per slot, by `MAX_RANDAO_COMMITMENT_REGISTRATIONS * SLOTS_PER_EPOCH * COMMITMENT_REGISTRATION_DELAY`: 3,072 entries for this minimal baseline, or 12,288 with 32 slots per epoch.

Historical operational defaults are a hash-chain length of `65,536`, `8` concurrent generation tasks and a generation queue limit of `500,000`. These are implementation settings, not consensus SSZ or fork parameters; preserve historical behavior subject to existing resource-safety improvements.

## Verification and interoperability

- Generate vectors independently of Teku using a separate Ethereum Keccak implementation, cross-check known answers, retain generator and inputs, and never manually alter generated outputs. Cover exact 49-byte chain inputs, exact 64-byte mix inputs, invalid and zero values, progressive-list serialization and tree roots.
- Run relevant unit, integration, regression and reference tests, including state-upgrade field preservation, fork transition, Gloas and Heze regression, legacy behavior, registration and activation. Report unavailable tests or fixtures as blockers; never claim a test passed without running it.
- Explicitly test the Gloas upgrade by comparing every inherited state field, including `deposit_requests_start_index` with both a populated value and the unset sentinel; check fork metadata, compatible transition-cache behavior, zero commitments for every existing validator, and the empty pending queue. Verify registry growth maintains index alignment and that the Gloas upgrade does not accept a Heze state.
- Coordinate with Grandine, Lodestar and other participating teams to identify matching Gloas + Keccak builds, configuration and fresh genesis, and validate transition, registration, activation, proposals, roots and finality in a multi-client Kurtosis network. This is coordination and verification of the approved choices, not an invitation to redesign them; other teams' agreement and successful Keccak interoperability have not been established.
