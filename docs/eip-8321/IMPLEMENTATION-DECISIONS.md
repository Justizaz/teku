# EIP-8321 Implementation Decisions

This document records confirmed requirements and decisions requiring confirmation. The reference draft is [EIP-8321](EIP-8321.md); its BLAKE3 choice is explicitly superseded by Ethereum Keccak-256. Other draft behavior applies unless explicitly superseded or separately agreed. Draft-derived working assumptions below are not independently confirmed decisions.

## Confirmed requirements

- Implement a feature fork directly on Gloas using the upstream Teku default-branch architecture, not as a child of Heze. Preserve existing Heze functionality and configurations. The former Heze/BLAKE3 implementation may inform reusable lifecycle logic, but not dictate fork architecture.
- Use Ethereum Keccak-256, not SHA-2, BLAKE3 or FIPS SHA3-256, for EIP-8321 chain and accumulator hashing. The earlier SHA-2 plan and the draft's BLAKE3 choice are superseded.
- Preserve unrelated Teku hashing, SSZ hashing and serialization semantics, BLS signing domains, and legacy BLS RANDAO behavior unless explicitly changed by a requirement.
- Generate test vectors independently of Teku, cross-check known answers, and retain the generator and inputs; do not manually edit generated vectors.
- Run relevant unit, integration, regression and reference tests, including fork transition, legacy behavior, registration and activation. Verify multi-client interoperability in Kurtosis with a separate client implementing the same Keccak variant and matching fork parameters. Report unavailable tests or partners as blockers and never claim a test passed without running it.

## Open protocol decisions

### Fork identity and scheduling

- **Working assumption:** A distinct EIP-8321 feature fork branches directly from Gloas; the existing milestone ordering and configuration builder do not establish a coherent scheduling model.
- **Why confirmation is needed:** Direct Gloas ancestry and preservation of Heze do not determine how both forks are represented, whether they can coexist in one schedule, or what transitions are supported.
- **Evidence or agreement needed:** An agreed fork name and architecture, supported schedules and transition rules, backed by review of upstream Teku scheduling and Heze regression scenarios.

### Activation version and epoch

- **Working assumption:** The fork needs its own version and activation epoch, presets and a disabled/default configuration.
- **Why confirmation is needed:** Values and interactions with existing Heze configurations are not established by the current requirements.
- **Evidence or agreement needed:** Agreed fork version, epoch, preset and default behavior, including collision checks and matching network configuration.

### Hash-chain byte encoding

- **Working assumption:** Adapt the draft to `Keccak256(ASCII("HASH_CHAIN_RANDAO") || reveal)`, with a raw 32-byte reveal, no length encoding or link index, and a 32-byte output.
- **Why confirmation is needed:** The draft specifies BLAKE3, while the agreed variant must be byte-for-byte interoperable with another implementation.
- **Evidence or agreement needed:** Agreement on exact input bytes and output, plus independently generated and cross-checked multi-link vectors shared with the interoperability partner.

### RANDAO accumulator input encoding

- **Working assumption:** Adapt the draft to `Keccak256(old_mix || raw_reveal)`, with each input exactly 32 bytes and no chain prefix.
- **Why confirmation is needed:** This is a separate hash operation from chain verification; a mismatch in input or order changes consensus state.
- **Evidence or agreement needed:** Agreement on encoding and ordering, with independent mix-update vectors and cross-client comparison.

### Domain separation and zero-value handling

- **Working assumption:** The raw `HASH_CHAIN_RANDAO` prefix applies only to chain links; zero commitments and chain values are forbidden, with zero state entries indicating the legacy path.
- **Why confirmation is needed:** Domain and sentinel rules must remain consistent under the hash substitution and with the agreed byte encoding.
- **Evidence or agreement needed:** Confirmation of the draft rules and negative vectors covering zero seeds, links, registrations and reveals, as well as both RANDAO paths.

### Registration signing semantics

- **Working assumption:** Use domain type `0x0F000000`, the genesis fork version and genesis validators root, with the draft's SSZ signing root and BLS verification.
- **Why confirmation is needed:** Signature domain construction must match other clients and remain separate from chain-hash domain separation.
- **Evidence or agreement needed:** Review against the draft and applicable consensus specifications, agreement with the partner, and independent valid and invalid signing vectors.

### Registration delay and limits

- **Working assumption:** Delay is three epochs, at least `MIN_SEED_LOOKAHEAD + 2`, with at most 128 registrations per block; duplicate pending registrations are rejected and activation follows the draft.
- **Why confirmation is needed:** Presets, configuration validation, activation boundaries and reorg behavior affect consensus and networking.
- **Evidence or agreement needed:** Agreed preset values and invariant, plus reviewed lifecycle, boundary, duplicate and reorg test cases.

### SSZ list types, field ordering and state initialization

- **Working assumption:** Append the draft's body fields; use bounded ordinary lists for registrations and validator commitments and a progressive pending queue. Upgrade from Gloas preserving existing fields, initializing one zero commitment per validator and an empty queue.
- **Why confirmation is needed:** The current scaffold differs from the draft and schema shape, order and initialization affect serialization and tree roots.
- **Evidence or agreement needed:** Review against the draft and Gloas schemas, agreed limits and field order, and independent serialization, root and upgrade vectors.

### Interoperability partner and fork parameters

- **Working assumption:** A separate consensus client must implement the same Keccak variant; an unmodified BLAKE3 client cannot demonstrate interoperability.
- **Why confirmation is needed:** No partner, client build, network parameters or acceptance criteria have been established.
- **Evidence or agreement needed:** Identify the client and build, agree on fork version, activation, presets and byte-level rules, and define Kurtosis scenarios and success criteria including transition, registration, activation, proposals, roots and finality.