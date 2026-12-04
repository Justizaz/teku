# EIP-8321 fork architecture

## Baselines and decisions

This is a static engineering map, not proof of runtime behavior. The upstream baseline `d5754e6` has Gloas and Heze; the current worktree adds M1 EIP-8321 scheduling and configuration, not an operational EIP spec. Historical Heze/BLAKE3 implementation `e78fc07bf75585bf74baa5219069ff17e4d268a6` is the behavioral reference, not the target ancestry or hash algorithm. See [porting map](PORTING-MAP.md).

The approved topology is Gloas → Heze, Gloas → EIP-8321, or Gloas alone; reject configurations enabling both successors, including equal epochs. Preserve existing Heze functionality and configuration. EIP-8321 is not a child of Heze. The approved hash operations, SSZ schemas, initialization and development-network baseline are recorded in [implementation decisions](IMPLEMENTATION-DECISIONS.md); engineering details and interoperability verification remain to be completed, not the approved protocol decisions reopened.

Unless otherwise specified, paths below are relative to `ethereum/spec/src/main/java/tech/pegasys/teku/spec/` and refer to current upstream.

## Current architecture and engineering work

### Scheduling and configuration

- `SpecMilestone.java` models Heze and EIP-8321 as siblings with Gloas as their predecessor, and exposes ancestry and selected-path helpers. Its ordinal comparisons still express total enum ordering, not ancestry or inherited capabilities.
- `config/builder/SpecConfigBuilder.java` selects a Gloas-derived Heze or EIP configuration and rejects both successors enabled, including at the same epoch. `config/SpecConfigAndParent.java` retains the selected parent chain; `config/SpecConfigReader.java` loads EIP parameters and the EIP builder exports overrides to raw configuration.
- `ForkSchedule.fromConfig` constructs selected-path scheduling metadata without constructing `SpecVersion` or EIP logic. It handles predecessor versions and equal-epoch eclipsing; activation checks use ancestry so a sibling is not treated as active. `Spec.java` uses selected-path construction and delegates activation to the schedule.
- `SpecFactory.java` and `SpecVersion.java` explicitly reject complete EIP spec construction until M2. Gloas and Heze remain constructible; generic spec fixtures exclude EIP while it is unsupported. EIP networking dispatch is explicitly unsupported and remains later work.
- M2 must address enum-prefix and ordinal assumptions in schema providers and registries; later API and networking capability gates also need sibling-aware review. Keep ordinal comparisons that genuinely represent total ordering.
- `logic/StateTransition.java` dispatches the destination upgrade on milestone change. Ensure EIP can upgrade only a Gloas state; no Heze → EIP transition is specified. `logic/versions/fulu/helpers/BpoForkSchedule.java` schedules blob parameters, not fork schemas or state upgrades.

### Schemas and upgrade

- `schemas/registry/SchemaRegistryBuilder.java`, `schemas/registry/BaseSchemaProvider.java`, `schemas/registry/SchemaRegistry.java` and `schemas/registry/SchemaCache.java` implement creator inheritance, registry construction and reuse in milestone order. Add EIP creators and make inheritance and cache reuse safe for the actual selected Gloas parent, not an intervening Heze sibling. Preserve existing Heze providers and verify isolation across configurations.
- Use `datastructures/state/beaconstate/versions/gloas/BeaconStateSchemaGloas.java` and `datastructures/blocks/blockbody/versions/gloas/BeaconBlockBodySchemaGloasImpl.java` as the inherited layouts, without Heze inactive fields. Append the approved fields:

| Container | Index | Field | Approved schema |
|---|---:|---|---|
| Beacon state | 46 | `randao_commitments` | Progressive list of `Bytes32`, maximum `VALIDATOR_REGISTRY_LIMIT` |
| Beacon state | 47 | `pending_randao_commitments` | Progressive list of `PendingRandaoCommitment`, no explicit SSZ maximum |
| Block body | 13 | `hash_chain_reveal` | `Bytes32` |
| Block body | 14 | `randao_commitment_registrations` | Progressive list of `SignedRandaoCommitmentRegistration`, maximum `MAX_RANDAO_COMMITMENT_REGISTRATIONS` |

  The ordered element fields and signing rules are specified in the decision record. Progressive lists with configured maxima are not ordinary bounded lists. Verify serialization, limits and independently generated roots; do not modify unrelated SSZ hashing.
- Implement a direct Gloas upgrade, informed by `logic/versions/gloas/forktransition/GloasStateUpgrade.java`, `logic/versions/heze/forktransition/HezeStateUpgrade.java` and `datastructures/state/beaconstate/common/BeaconStateFields.java`. Preserve every applicable Gloas field, including `deposit_requests_start_index` and its `UInt64.MAX_VALUE` sentinel, plus fork metadata and compatible caches. Initialize one zero commitment per existing validator and an empty pending list; maintain index alignment as validators are added. Review `datastructures/state/beaconstate/common/TransitionCaches.java` and target-schema list conversions rather than blindly copying either upgrade.

### Gloas integration points

- `logic/versions/gloas/SpecLogicGloas.java` assembles Gloas logic; `logic/versions/gloas/block/BlockProcessorGloas.java`, `logic/versions/gloas/statetransition/epoch/EpochProcessorGloas.java` and `logic/versions/gloas/helpers/BeaconStateMutatorsGloas.java` are the current block, epoch and validator-growth integration starting points. Add feature-specific logic preserving historical registration, delayed activation and registered/unregistered proposer behavior while retaining legacy BLS RANDAO.
- `infrastructure/crypto/src/main/java/tech/pegasys/teku/infrastructure/crypto/Hash.java` provides Ethereum `keccak256`. Chain links use `Keccak256(ASCII("HASH_CHAIN_RANDAO") || preimage)`; mix updates use `Keccak256(old_mix || reveal)`. These distinct operations must not change SSZ, BLS domains, or legacy SHA-256/XOR behavior.
- Current operational integration starts at `beacon/validator/src/main/java/tech/pegasys/teku/validator/coordinator/BlockOperationSelectorFactory.java`, `validator/client/src/main/java/tech/pegasys/teku/validator/client/duties/BlockProductionDuty.java`, `networking/eth2/src/main/java/tech/pegasys/teku/networking/eth2/gossip/forks/versions/GossipForkSubscriptionsGloas.java`, `services/beaconchain/src/main/java/tech/pegasys/teku/services/beaconchain/BeaconChainController.java`, and `ethereum/statetransition/src/main/java/tech/pegasys/teku/statetransition/OperationsReOrgManager.java`. The porting map covers API, pool, storage and validator lifecycle work.

## Verification required for implementation

- Cover Gloas-only and each successor, both-enabled rejection, disabled/default forks, epoch ordering, equal epochs, genesis and normal activation, fork versions, supported milestones, schema isolation and unchanged Heze behavior.
- Test every inherited state field with distinct values and the deposit-index sentinel, empty/nonempty validator sets, new-field initialization, validator growth, transition caches, serialization, limits and independent roots. Verify only Gloas → EIP upgrade is allowed.
- Generate and retain independent Ethereum Keccak vectors and inputs for exact chain and mix encodings, zero/invalid inputs and SSZ roots. Cover legacy BLS and unrelated hashing regression, registration, signatures, delayed activation, proposal, pool, gossip, storage and reorgs.
- Run focused unit, integration, regression and reference suites and multi-client Kurtosis with a separate client implementing the same Keccak variant and matching parameters. The decision record's selected minimal devnet parameters are a baseline; partner availability and successful interoperability remain unverified. No tests or interoperability runs were performed for this documentation update.
