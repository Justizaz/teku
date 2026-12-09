package tech.pegasys.teku.spec.logic.versions.eip8321.block;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.apache.tuweni.bytes.Bytes;
import org.apache.tuweni.bytes.Bytes32;
import org.apache.tuweni.bytes.Bytes48;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.bls.BLS;
import tech.pegasys.teku.bls.BLSKeyPair;
import tech.pegasys.teku.bls.BLSPublicKey;
import tech.pegasys.teku.bls.BLSSignature;
import tech.pegasys.teku.bls.BLSSignatureVerifier;
import tech.pegasys.teku.bls.BLSTestUtil;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.bytes.Bytes4;
import tech.pegasys.teku.infrastructure.crypto.Hash;
import tech.pegasys.teku.infrastructure.ssz.SszData;
import tech.pegasys.teku.infrastructure.ssz.SszList;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.cache.IndexedAttestationCache;
import tech.pegasys.teku.spec.constants.Domain;
import tech.pegasys.teku.spec.datastructures.blocks.BeaconBlock;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBeaconBlock;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBlockAndState;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.BeaconBlockBody;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodyBuilderEip8321;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodyEip8321;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodySchemaEip8321;
import tech.pegasys.teku.spec.datastructures.epbs.versions.gloas.ExecutionPayloadBid;
import tech.pegasys.teku.spec.datastructures.execution.ExecutionRequests;
import tech.pegasys.teku.spec.datastructures.execution.ExecutionRequestsSchema;
import tech.pegasys.teku.spec.datastructures.execution.versions.electra.DepositRequest;
import tech.pegasys.teku.spec.datastructures.operations.PendingRandaoCommitment;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.ForkData;
import tech.pegasys.teku.spec.datastructures.state.Fork;
import tech.pegasys.teku.spec.datastructures.state.ForkInfo;
import tech.pegasys.teku.spec.datastructures.state.Validator;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.BeaconStateEip8321;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.MutableBeaconStateEip8321;
import tech.pegasys.teku.spec.generator.ChainBuilder;
import tech.pegasys.teku.spec.logic.common.statetransition.blockvalidator.BatchSignatureVerifierImpl;
import tech.pegasys.teku.spec.logic.common.statetransition.blockvalidator.BlockValidationResult;
import tech.pegasys.teku.spec.logic.common.statetransition.exceptions.BlockProcessingException;
import tech.pegasys.teku.spec.logic.common.util.HashChainRandaoUtil;
import tech.pegasys.teku.spec.signatures.SigningRootUtil;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;
import tech.pegasys.teku.storage.storageSystem.StorageSystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BlockProcessorEip8321Test {
    private final Spec spec = TestSpecFactory.createMinimalEip8321();
    private final DataStructureUtil dataStructureUtil = new DataStructureUtil(spec);
    private final BlockProcessorEip8321 blockProcessor =
        (BlockProcessorEip8321) spec.getGenesisSpec().getBlockProcessor();

    private final BLSKeyPair proposerKeyPair = BLSTestUtil.randomKeyPair(42);

    @Test
    void verifyRandao_hashChain_validReveal_shouldSucceed() {
        final Bytes32 reveal = dataStructureUtil.randomBytes32();
        final Bytes32 commitment = HashChainRandaoUtil.computeCommitment(reveal);

        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, commitment);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final BeaconBlock block =
            createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), BLSSignature.infinity(), reveal);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isTrue();
    }

    @Test
    void verifyRandao_hashChain_zeroReveal_shouldFail() {
        final Bytes32 reveal = dataStructureUtil.randomBytes32();
        final Bytes32 commitment = HashChainRandaoUtil.computeCommitment(reveal);

        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, commitment);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final BeaconBlock block =
            createBlock(
                UInt64.ZERO, UInt64.valueOf(proposerIndex), BLSSignature.infinity(), Bytes32.ZERO);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason()).contains("Hash chain reveal is zero.");
    }

    @Test
    void verifyRandao_hashChain_invalidPreimage_shouldFail() {
        final Bytes32 actualPreimage = dataStructureUtil.randomBytes32();
        final Bytes32 badPreimage = dataStructureUtil.randomBytes32();
        final Bytes32 commitment = HashChainRandaoUtil.computeCommitment(actualPreimage);

        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, commitment);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final BeaconBlock block =
            createBlock(
                UInt64.ZERO, UInt64.valueOf(proposerIndex), BLSSignature.infinity(), badPreimage);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason()).contains("Hash chain reveal is invalid.");
    }

    @Test
    void verifyRandao_hashChain_nonInfinityBLSSignature_shouldFail() {
        final Bytes32 reveal = dataStructureUtil.randomBytes32();
        final Bytes32 commitment = HashChainRandaoUtil.computeCommitment(reveal);
        final BLSSignature randomSignature = dataStructureUtil.randomSignature();

        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, commitment);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final BeaconBlock block =
            createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), randomSignature, reveal);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason())
            .contains("Expected BLS signature at infinity for hash chain reveal.");
    }

    @Test
    void verifyRandao_legacy_validBLSSignature_shouldSucceed() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final UInt64 epoch = spec.computeEpochAtSlot(UInt64.ZERO);
        final Bytes32 domain =
            spec.getDomain(Domain.RANDAO, epoch, state.getFork(), state.getGenesisValidatorsRoot());
        final Bytes signingRoot = spec.computeSigningRoot(epoch, domain);
        final BLSSignature validSignature = BLS.sign(proposerKeyPair.getSecretKey(), signingRoot);

        final BeaconBlock block =
            createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), validSignature, Bytes32.ZERO);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isTrue();
    }

    @Test
    void verifyRandao_legacy_nonZeroHashChainReveal_shouldFail() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final UInt64 epoch = spec.computeEpochAtSlot(UInt64.ZERO);
        final Bytes32 domain =
            spec.getDomain(Domain.RANDAO, epoch, state.getFork(), state.getGenesisValidatorsRoot());
        final Bytes signingRoot = spec.computeSigningRoot(epoch, domain);
        final BLSSignature validSignature = BLS.sign(proposerKeyPair.getSecretKey(), signingRoot);
        final Bytes32 nonZeroReveal = dataStructureUtil.randomBytes32();

        final BeaconBlock block =
            createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), validSignature, nonZeroReveal);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason())
            .contains("Expected zero hash chain reveal for legacy RANDAO.");
    }

    @Test
    void verifyRandao_legacy_invalidBLSSignature_shouldFail() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final BLSSignature invalidSignature = dataStructureUtil.randomSignature();

        final BeaconBlock block =
            createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), invalidSignature, Bytes32.ZERO);

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason()).contains("Randao reveal is invalid.");
    }

    @Test
    void verifyRandao_doesNotMutateState() {
        final Bytes32 reveal = dataStructureUtil.randomBytes32();
        final Bytes32 commitment = HashChainRandaoUtil.computeCommitment(reveal);

        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, commitment);
        final Bytes32 preHashRoot = state.hashTreeRoot();
        final int proposerIndex = spec.getBeaconProposerIndex(state, UInt64.ZERO);
        final BeaconBlock block =
            createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), BLSSignature.infinity(), reveal);

        blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(state.hashTreeRoot()).isEqualTo(preHashRoot);
    }

    @Test
    void processRandaoNoValidation_hashChain_updatesMixAndCommitment() throws Exception {
        final Bytes32 reveal = dataStructureUtil.randomBytes32();
        final Bytes32 commitment = HashChainRandaoUtil.computeCommitment(reveal);

        final BeaconStateEip8321 preState = createStateWithProposer(proposerKeyPair, commitment);
        final int proposerIndex = spec.getBeaconProposerIndex(preState, UInt64.ZERO);
        final UInt64 epoch = spec.computeEpochAtSlot(UInt64.ZERO);
        final Bytes32 initialMix = spec.getRandaoMix(preState, epoch);
        final int mixIndex =
            epoch.mod(spec.getGenesisSpecConfig().getEpochsPerHistoricalVector()).intValue();

        final BeaconBlockBody body = createBlockBody(BLSSignature.infinity(), reveal);
        final MutableBeaconStateEip8321 mutableState = preState.createWritableCopy();

        blockProcessor.processRandaoNoValidation(mutableState, body);

        final Bytes32 expectedMix = HashChainRandaoUtil.computeNextMix(initialMix, reveal);
        assertThat(mutableState.getRandaoMixes().get(mixIndex).get()).isEqualTo(expectedMix);
        assertThat(mutableState.getRandaoCommitments().get(proposerIndex).get()).isEqualTo(reveal);
    }

    @Test
    void hashChain_twoSequentialRandaoUpdatesConsumeOneLinkEach() throws Exception {
        final Bytes32 secondReveal = Bytes32.fromHexString("0x" + "01".repeat(32));
        final Bytes32 firstReveal = Bytes32.fromHexString(
            "0x8b6befd1e7f81a1acc0c469e287d3ffa0dafb683685fbbd481a6d10e1d564aa5");
        final Bytes32 initialCommitment = Bytes32.fromHexString(
            "0x49dc0b53f6932b1fce9215b9ad6acb462de0b6c90d9b0714d3fded20cc3662c6");
        final BeaconStateEip8321 preState = createStateWithProposer(proposerKeyPair, initialCommitment);
        final int proposerIndex = spec.getBeaconProposerIndex(preState, UInt64.ZERO);
        final UInt64 epoch = spec.computeEpochAtSlot(UInt64.ZERO);
        final int mixIndex = epoch.mod(spec.getGenesisSpecConfig().getEpochsPerHistoricalVector()).intValue();
        final Bytes32 initialMix = spec.getRandaoMix(preState, epoch);
        final MutableBeaconStateEip8321 state = preState.createWritableCopy();
        final BeaconBlock first = createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), BLSSignature.infinity(), firstReveal);
        final BeaconBlock second = createBlock(UInt64.ZERO, UInt64.valueOf(proposerIndex), BLSSignature.infinity(), secondReveal);

        assertThat(blockProcessor.verifyRandao(state, second, BLSSignatureVerifier.SIMPLE).isValid()).isFalse();
        assertThat(blockProcessor.verifyRandao(state, first, BLSSignatureVerifier.SIMPLE).isValid()).isTrue();
        blockProcessor.processRandaoNoValidation(state, first.getBody());
        final Bytes32 firstMix = HashChainRandaoUtil.computeNextMix(initialMix, firstReveal);
        assertThat(state.getRandaoCommitments().get(proposerIndex).get()).isEqualTo(firstReveal);
        assertThat(state.getRandaoMixes().get(mixIndex).get()).isEqualTo(firstMix);
        assertThat(blockProcessor.verifyRandao(state, first, BLSSignatureVerifier.SIMPLE).isValid()).isFalse();
        assertThat(blockProcessor.verifyRandao(state, second, BLSSignatureVerifier.SIMPLE).isValid()).isTrue();
        blockProcessor.processRandaoNoValidation(state, second.getBody());
        assertThat(state.getRandaoCommitments().get(proposerIndex).get()).isEqualTo(secondReveal);
        assertThat(state.getRandaoMixes().get(mixIndex).get())
            .isEqualTo(HashChainRandaoUtil.computeNextMix(firstMix, secondReveal));
    }

    @Test
    void processRandaoNoValidation_legacy_updatesMixAndLeavesCommitmentUnchanged() throws Exception {
        final BeaconStateEip8321 preState = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final int proposerIndex = spec.getBeaconProposerIndex(preState, UInt64.ZERO);
        final UInt64 epoch = spec.computeEpochAtSlot(UInt64.ZERO);
        final Bytes32 initialMix = spec.getRandaoMix(preState, epoch);
        final int mixIndex =
            epoch.mod(spec.getGenesisSpecConfig().getEpochsPerHistoricalVector()).intValue();

        final BLSSignature signature = dataStructureUtil.randomSignature();
        final BeaconBlockBody body = createBlockBody(signature, Bytes32.ZERO);
        final MutableBeaconStateEip8321 mutableState = preState.createWritableCopy();

        blockProcessor.processRandaoNoValidation(mutableState, body);

        final Bytes32 expectedMix = initialMix.xor(Hash.sha256(signature.toSSZBytes()));
        assertThat(mutableState.getRandaoMixes().get(mixIndex).get()).isEqualTo(expectedMix);
        assertThat(mutableState.getRandaoCommitments().get(proposerIndex).get())
            .isEqualTo(Bytes32.ZERO);
    }

    @Test
    void regression_gloasBehaviorUnchanged() {
        final Spec specGloas = TestSpecFactory.createMinimalGloas();
        final DataStructureUtil gloasUtil = new DataStructureUtil(specGloas);

        final BeaconState baseState = gloasUtil.randomBeaconStateWithActiveValidators(16, UInt64.ZERO);
        final int proposerIndex = specGloas.getBeaconProposerIndex(baseState, UInt64.ZERO);

        final BeaconState state =
            baseState.updated(
                mutableState -> {
                    final Validator currentProposer = mutableState.getValidators().get(proposerIndex);
                    final Validator updatedProposer =
                        new Validator(
                            proposerKeyPair.getPublicKey(),
                            currentProposer.getWithdrawalCredentials(),
                            currentProposer.getEffectiveBalance(),
                            currentProposer.isSlashed(),
                            currentProposer.getActivationEligibilityEpoch(),
                            currentProposer.getActivationEpoch(),
                            currentProposer.getExitEpoch(),
                            currentProposer.getWithdrawableEpoch());
                    mutableState.getValidators().set(proposerIndex, updatedProposer);
                });

        final UInt64 epoch = specGloas.computeEpochAtSlot(UInt64.ZERO);
        final Bytes32 domain =
            specGloas.getDomain(
                Domain.RANDAO, epoch, state.getFork(), state.getGenesisValidatorsRoot());
        final Bytes signingRoot = specGloas.computeSigningRoot(epoch, domain);
        final BLSSignature validSignature = BLS.sign(proposerKeyPair.getSecretKey(), signingRoot);

        final BeaconBlock block =
            new BeaconBlock(
                specGloas.getGenesisSchemaDefinitions().getBeaconBlockSchema(),
                UInt64.ZERO,
                UInt64.valueOf(proposerIndex),
                gloasUtil.randomBytes32(),
                gloasUtil.randomBytes32(),
                gloasUtil.randomBeaconBlockBody(
                    UInt64.ZERO, builder -> builder.randaoReveal(validSignature)));

        final BlockValidationResult result =
            blockProcessor.verifyRandao(state, block, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isTrue();
    }

    @Test
    void independentRegistrationSigningVectorsUseGenesisFork() throws Exception {
        final JsonNode vectors = new ObjectMapper().readTree(
            getClass().getResourceAsStream("/eip8321-registration-signing/vectors.json"));
        final Bytes32 genesisRoot = Bytes32.fromHexString("0x" + vectors.get("genesis_validators_root").asText());
        final Bytes4 genesisVersion = Bytes4.fromHexString("0x" + vectors.get("genesis_fork_version").asText());
        final Bytes4 currentVersion = Bytes4.fromHexString("0x" + vectors.get("current_fork_version").asText());
        assertThat(spec.getGenesisSpecConfig().getGenesisForkVersion()).isEqualTo(genesisVersion);
        assertThat(currentVersion).isNotEqualTo(genesisVersion);
        final BLSPublicKey publicKey = BLSPublicKey.fromBytesCompressed(
            Bytes48.fromHexString("0x" + vectors.get("public_key").asText()));
        final BeaconStateEip8321 state = setValidatorPubKey(
                createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, publicKey)
            .updatedEip8321(mutable -> {
                mutable.setGenesisValidatorsRoot(genesisRoot);
                mutable.setFork(new Fork(genesisVersion, currentVersion, UInt64.ZERO));
            });
        final RandaoCommitmentRegistration registration = new RandaoCommitmentRegistration(
            UInt64.ONE, Bytes32.fromHexString("0x" + vectors.get("commitment").asText()));
        final Bytes signingRoot = new SigningRootUtil(spec)
            .signingRootForRandaoCommitmentRegistration(registration, state.getGenesisValidatorsRoot());
        assertThat(registration.hashTreeRoot()).isEqualTo(Bytes32.fromHexString("0x" + vectors.get("message_root").asText()));
        assertThat(signingRoot).isEqualTo(Bytes32.fromHexString("0x" + vectors.get("genesis").get("signing_root").asText()));
        for (final String variant : List.of("genesis", "current", "old_domain")) {
            final BLSSignature signature = BLSSignature.fromBytesCompressed(
                Bytes.fromHexString("0x" + vectors.get(variant).get("signature").asText()));
            final boolean expected = variant.equals("genesis");
            // This is the same root and verifier used by registration gossip.
            assertThat(BLSSignatureVerifier.SIMPLE.verify(publicKey, signingRoot, signature))
                .as(variant).isEqualTo(expected);
            final SignedRandaoCommitmentRegistration signed =
                new SignedRandaoCommitmentRegistration(registration, signature);
            assertThat(blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                    state, createRegistrationsList(signed), BLSSignatureVerifier.SIMPLE).isValid())
                .as(variant).isEqualTo(expected);
        }
    }

    @Test
    void mainnetFixtureRegistrationUsesSpecifiedDomain() {
        final Spec mainnet = TestSpecFactory.createMainnetEip8321();
        final BlockProcessorEip8321 mainnetProcessor =
            (BlockProcessorEip8321) mainnet.getGenesisSpec().getBlockProcessor();
        final Bytes32 genesisRoot = Bytes32.fromHexString(
            "0xa133892d56776984a765447ef138af1afdba833bcf2ecc76680e4e4dbe57d2b2");
        final BLSPublicKey publicKey = BLSPublicKey.fromBytesCompressed(Bytes48.fromHexString(
            "0x97f1d3a73197d7942695638c4fa9ac0fc3688c4f9774b905a14e3a3f171bac586c55e83ff97a1aeffb3af00adb22c6bb"));
        final BeaconStateEip8321 state = setValidatorPubKey(
                createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 0, publicKey)
            .updatedEip8321(mutable -> mutable.setGenesisValidatorsRoot(genesisRoot));
        final RandaoCommitmentRegistration registration = new RandaoCommitmentRegistration(
            UInt64.ZERO, Bytes32.fromHexString(
                "0xf9e0c2aa2fac662d8ae42f36deab358db9d6d56239766ec94e8ea6e8737422bb"));
        final Bytes32 domain = mainnet.getGenesisSpec().miscHelpers().computeDomain(
            Domain.DOMAIN_RANDAO_COMMITMENT_REGISTRATION, genesisRoot);
        assertThat(domain).isEqualTo(Bytes32.fromHexString(
            "0x11000000e6a0a79fb94dda6b3043a53b3caf510a56cbccd3acfd7dfab4e826e3"));
        final Bytes root = new SigningRootUtil(mainnet)
            .signingRootForRandaoCommitmentRegistration(registration, genesisRoot);
        assertThat(root).isEqualTo(Bytes32.fromHexString(
            "0x20f1c277b174fd6fa1e489f572f660de5003e3398b360169dc5a84370049cd4d"));
        final BLSSignature fixtureSignature = BLSSignature.fromBytesCompressed(Bytes.fromHexString(
            "0xa9ae9a53cdea138f3b596f3d38970161ca1f8ccedf21aef5922282c8427894f9c219fc8c7929361d7eee546ff3c251ff0ef85ef8b7f212e42c3e964fe41c8522bf74ef534741f6abcbe53ec992651c7eea2f975cbb0ad21e2ba9f8ce9c565d88"));
        final BLSSignature oldDomainSignature = BLSSignature.fromBytesCompressed(Bytes.fromHexString(
            "0x8bf7c646043174be965aae4d8cd9da69ba7cf44b58fa4f59d24dc0a7bb10224c6c6303f46c69691aa99f4a835da396900a4afff9393b3298c969566bc5ff94e22b865450ed444becae2c48131564f9b84eb9f3700dc9ca5ce5fff27918d2732a"));
        assertThat(BLSSignatureVerifier.SIMPLE.verify(publicKey, root, fixtureSignature)).isTrue();
        assertThat(BLSSignatureVerifier.SIMPLE.verify(publicKey, root, oldDomainSignature)).isFalse();
        assertThat(mainnetProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                state, createRegistrationsList(new SignedRandaoCommitmentRegistration(registration, fixtureSignature)),
                BLSSignatureVerifier.SIMPLE).isValid()).isTrue();
        assertThat(mainnetProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                state, createRegistrationsList(new SignedRandaoCommitmentRegistration(registration, oldDomainSignature)),
                BLSSignatureVerifier.SIMPLE).isValid()).isFalse();
    }

    @Test
    void registrationSigningDomainAndBlockVerification() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair keyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, keyPair);
        final RandaoCommitmentRegistration registration =
            new RandaoCommitmentRegistration(UInt64.ONE, dataStructureUtil.randomBytes32());
        final Bytes32 forkDataRoot =
            new ForkData(
                    spec.getGenesisSpec().getConfig().getGenesisForkVersion(),
                    stateWithValidator.getGenesisValidatorsRoot())
                .hashTreeRoot();
        final Bytes32 expectedDomain =
            Bytes32.wrap(Bytes.concatenate(Bytes.fromHexString("0x11000000"), forkDataRoot.slice(0, 28)));
        final Bytes expectedRoot =
            spec.getGenesisSpec().miscHelpers().computeSigningRoot(registration, expectedDomain);
        assertThat(
                new SigningRootUtil(spec)
                    .signingRootForRandaoCommitmentRegistration(
                        registration, stateWithValidator.getGenesisValidatorsRoot()))
            .isEqualTo(expectedRoot);
        assertThat(Domain.RANDAO).isEqualTo(Bytes4.fromHexString("0x02000000"));
        assertThat(Domain.INCLUSION_LIST_COMMITTEE).isEqualTo(Bytes4.fromHexString("0x10000000"));
        assertThat(Domain.BUILDER_DEPOSIT).isEqualTo(Bytes4.fromHexString("0x0E000000"));

        final SignedRandaoCommitmentRegistration valid =
            new SignedRandaoCommitmentRegistration(
                registration, BLS.sign(keyPair.getSecretKey(), expectedRoot));
        final Bytes32 oldDomain =
            Bytes32.wrap(Bytes.concatenate(Bytes.fromHexString("0x0F000000"), forkDataRoot.slice(0, 28)));
        final SignedRandaoCommitmentRegistration old =
            new SignedRandaoCommitmentRegistration(
                registration,
                BLS.sign(
                    keyPair.getSecretKey(),
                    spec.getGenesisSpec().miscHelpers().computeSigningRoot(registration, oldDomain)));
        assertThat(
                blockProcessor
                    .verifyRandaoCommitmentRegistrationsPreProcessing(
                        stateWithValidator, createRegistrationsList(valid), BLSSignatureVerifier.SIMPLE)
                    .isValid())
            .isTrue();
        final BlockValidationResult oldResult =
            blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                stateWithValidator, createRegistrationsList(old), BLSSignatureVerifier.SIMPLE);
        assertThat(oldResult.isValid()).isFalse();
        assertThat(oldResult.getFailureReason()).contains("signature is invalid");
    }

    @Test
    void verifyRandaoCommitmentRegistrations_validRegistration_shouldSucceed() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        final Bytes32 commitment = dataStructureUtil.randomBytes32();
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(stateWithValidator, validatorKeyPair, 1, commitment);

        final SszList<SignedRandaoCommitmentRegistration> registrations =
            createRegistrationsList(registration);

        final BlockValidationResult result =
            blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                stateWithValidator, registrations, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isTrue();
    }

    @Test
    void verifyRandaoCommitmentRegistrations_duplicateInBlock_shouldFail() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        final SignedRandaoCommitmentRegistration reg1 =
            createSignedRegistration(
                stateWithValidator, validatorKeyPair, 1, dataStructureUtil.randomBytes32());
        final SignedRandaoCommitmentRegistration reg2 =
            createSignedRegistration(
                stateWithValidator, validatorKeyPair, 1, dataStructureUtil.randomBytes32());

        final SszList<SignedRandaoCommitmentRegistration> registrations =
            createRegistrationsList(reg1, reg2);

        final BlockValidationResult result =
            blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                stateWithValidator, registrations, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason())
            .contains("Duplicated RandaoCommitmentRegistration for validator 1");
    }

    @Test
    void verifyRandaoCommitmentRegistrations_invalidSignature_shouldFail() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BLSKeyPair wrongKeyPair = BLSTestUtil.randomKeyPair(101);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        // Signed with wrong key
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(
                stateWithValidator, wrongKeyPair, 1, dataStructureUtil.randomBytes32());

        final SszList<SignedRandaoCommitmentRegistration> registrations =
            createRegistrationsList(registration);

        final BlockValidationResult result =
            blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                stateWithValidator, registrations, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason())
            .contains("RandaoCommitmentRegistration signature is invalid");
    }

    @Test
    void verifyRandaoCommitmentRegistrations_alreadyRegistered_shouldFail() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator =
            setValidatorPubKey(state, 1, validatorKeyPair)
                .updatedEip8321(
                    mutableState ->
                        mutableState
                            .getRandaoCommitments()
                            .set(1, SszBytes32.of(dataStructureUtil.randomBytes32())));

        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(
                stateWithValidator, validatorKeyPair, 1, dataStructureUtil.randomBytes32());

        final SszList<SignedRandaoCommitmentRegistration> registrations =
            createRegistrationsList(registration);

        final BlockValidationResult result =
            blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                stateWithValidator, registrations, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason()).contains("already has a registered commitment");
    }

    @Test
    void verifyRandaoCommitmentRegistrations_zeroCommitment_shouldFail() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(stateWithValidator, validatorKeyPair, 1, Bytes32.ZERO);

        final SszList<SignedRandaoCommitmentRegistration> registrations =
            createRegistrationsList(registration);

        final BlockValidationResult result =
            blockProcessor.verifyRandaoCommitmentRegistrationsPreProcessing(
                stateWithValidator, registrations, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isFalse();
        assertThat(result.getFailureReason()).contains("Commitment cannot be zero");
    }

    @Test
    void processRandaoCommitmentRegistrations_shouldAppendPendingCommitment() throws Exception {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validator1KeyPair = BLSTestUtil.randomKeyPair(101);
        final BLSKeyPair validator2KeyPair = BLSTestUtil.randomKeyPair(102);
        BeaconStateEip8321 stateWithValidators = setValidatorPubKey(state, 1, validator1KeyPair);
        stateWithValidators = setValidatorPubKey(stateWithValidators, 2, validator2KeyPair);

        final Bytes32 commitment1 = dataStructureUtil.randomBytes32();
        final Bytes32 commitment2 = dataStructureUtil.randomBytes32();

        final SignedRandaoCommitmentRegistration reg1 =
            createSignedRegistration(stateWithValidators, validator1KeyPair, 1, commitment1);
        final SignedRandaoCommitmentRegistration reg2 =
            createSignedRegistration(stateWithValidators, validator2KeyPair, 2, commitment2);

        final SszList<SignedRandaoCommitmentRegistration> registrations =
            createRegistrationsList(reg1, reg2);

        final MutableBeaconStateEip8321 mutableState = stateWithValidators.createWritableCopy();
        blockProcessor.processRandaoCommitmentRegistrations(
            mutableState, registrations, BLSSignatureVerifier.SIMPLE);

        final UInt64 expectedActivationEpoch =
            spec.computeEpochAtSlot(mutableState.getSlot())
                .plus(
                    spec.getGenesisSpecConfig()
                        .toVersionEip8321()
                        .orElseThrow()
                        .getCommitmentRegistrationDelay());

        assertThat(mutableState.getPendingRandaoCommitments()).hasSize(2);
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getValidatorIndex())
            .isEqualTo(UInt64.valueOf(1));
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getCommitment())
            .isEqualTo(commitment1);
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getActivationEpoch())
            .isEqualTo(expectedActivationEpoch);

        assertThat(mutableState.getPendingRandaoCommitments().get(1).getValidatorIndex())
            .isEqualTo(UInt64.valueOf(2));
        assertThat(mutableState.getPendingRandaoCommitments().get(1).getCommitment())
            .isEqualTo(commitment2);
        assertThat(mutableState.getPendingRandaoCommitments().get(1).getActivationEpoch())
            .isEqualTo(expectedActivationEpoch);
    }

    @Test
    void processRandaoCommitmentRegistrations_usesCallerVerifier() throws Exception {
        final BLSKeyPair key = BLSTestUtil.randomKeyPair(210);
        final BeaconStateEip8321 state =
            setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, key);
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(state, key, 1, dataStructureUtil.randomBytes32());
        final BLSSignatureVerifier verifier = mock(BLSSignatureVerifier.class);
        when(verifier.verify(any(BLSPublicKey.class), any(), any())).thenReturn(true);
        final MutableBeaconStateEip8321 mutableState = state.createWritableCopy();

        blockProcessor.processRandaoCommitmentRegistrations(
            mutableState, createRegistrationsList(registration), verifier);

        verify(verifier).verify(eq(key.getPublicKey()), any(), eq(registration.getSignature()));
        assertThat(mutableState.getPendingRandaoCommitments()).hasSize(1);
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getCommitment())
            .isEqualTo(registration.getMessage().getCommitment());
    }

    @Test
    void processOperationsWithSignatureVerifier_rejectsWhenCallerVerifierRejects() {
        final BLSKeyPair key = BLSTestUtil.randomKeyPair(211);
        final BeaconStateEip8321 state =
            setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, key);
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(state, key, 1, dataStructureUtil.randomBytes32());
        final BLSSignatureVerifier verifier = mock(BLSSignatureVerifier.class);
        final MutableBeaconStateEip8321 mutableState = state.createWritableCopy();
        final BeaconBlockBody body = createBlockBody(BLSSignature.infinity(), Bytes32.ZERO, registration);

        assertThatThrownBy(
                () -> blockProcessor.processOperationsWithSignatureVerifier(
                    mutableState, body, IndexedAttestationCache.NOOP, () -> null, UInt64.ZERO,
                    verifier))
            .isInstanceOf(BlockProcessingException.class)
            .hasMessageContaining("RandaoCommitmentRegistration signature is invalid");
        verify(verifier).verify(eq(key.getPublicKey()), any(), eq(registration.getSignature()));
        assertThat(mutableState.getPendingRandaoCommitments())
            .containsExactlyElementsOf(state.getPendingRandaoCommitments());
    }

    @Test
    void processOperations_laterDuplicateOrInvalidRegistration_preservesExistingPending() {
        final BLSKeyPair key1 = BLSTestUtil.randomKeyPair(212);
        final BLSKeyPair key2 = BLSTestUtil.randomKeyPair(213);
        final PendingRandaoCommitment pending =
            new PendingRandaoCommitment(UInt64.valueOf(3), dataStructureUtil.randomBytes32(), UInt64.ONE);
        final BeaconStateEip8321 state =
            setValidatorPubKey(
                    setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, key1),
                    2, key2)
                .updatedEip8321(mutable -> mutable.getPendingRandaoCommitments().append(pending));
        final SignedRandaoCommitmentRegistration valid =
            createSignedRegistration(state, key1, 1, dataStructureUtil.randomBytes32());
        final SignedRandaoCommitmentRegistration invalid =
            createSignedRegistration(state, key1, 2, dataStructureUtil.randomBytes32());

        assertOperationRejected(state, "Duplicated RandaoCommitmentRegistration", valid, valid);
        assertOperationRejected(state, "RandaoCommitmentRegistration signature is invalid", valid, invalid);
    }

    @Test
    void processOperations_existingCommitment_preservesPending() {
        final BLSKeyPair key = BLSTestUtil.randomKeyPair(214);
        final PendingRandaoCommitment pending =
            new PendingRandaoCommitment(UInt64.valueOf(3), dataStructureUtil.randomBytes32(), UInt64.ONE);
        final BeaconStateEip8321 state =
            setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, key)
                .updatedEip8321(mutable -> {
                    mutable.getRandaoCommitments().set(1, SszBytes32.of(dataStructureUtil.randomBytes32()));
                    mutable.getPendingRandaoCommitments().append(pending);
                });
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(state, key, 1, dataStructureUtil.randomBytes32());

        assertOperationRejected(state, "already has a registered commitment", registration);
    }

    @Test
    void validateBlockPreProcessing_withRegistrations_shouldSucceed() throws Exception {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        final Bytes32 commitment = dataStructureUtil.randomBytes32();
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(stateWithValidator, validatorKeyPair, 1, commitment);

        final BeaconBlock block =
            createBlock(
                UInt64.ZERO,
                UInt64.valueOf(spec.getBeaconProposerIndex(stateWithValidator, UInt64.ZERO)),
                BLSSignature.infinity(),
                Bytes32.ZERO,
                registration);

        final SignedBeaconBlock signedBlock =
            spec.getGenesisSchemaDefinitions()
                .getSignedBeaconBlockSchema()
                .create(block, BLSSignature.empty());

        final BlockValidationResult result =
            blockProcessor.validateBlockPreProcessing(
                stateWithValidator, signedBlock, BLSSignatureVerifier.SIMPLE);

        assertThat(result.isValid()).isTrue();
    }

    @Test
    void registrationValidationIsDeferredUntilOperations() throws Exception {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(
                state, proposerKeyPair, 9999, dataStructureUtil.randomBytes32());
        final BeaconBlock block =
            createBlock(
                UInt64.ZERO, UInt64.ZERO, BLSSignature.infinity(), Bytes32.ZERO, registration);
        final SignedBeaconBlock signedBlock =
            spec.getGenesisSchemaDefinitions()
                .getSignedBeaconBlockSchema()
                .create(block, BLSSignature.empty());

        assertThat(
                blockProcessor
                    .validateBlockPreProcessing(state, signedBlock, BLSSignatureVerifier.SIMPLE)
                    .isValid())
            .isTrue();
        final MutableBeaconStateEip8321 mutableState = state.createWritableCopy();
        assertThatThrownBy(
                () -> blockProcessor.processOperationsWithSignatureVerifier(
                    mutableState, block.getBody(), IndexedAttestationCache.NOOP, () -> null,
                    UInt64.ZERO, BLSSignatureVerifier.SIMPLE))
            .isInstanceOf(BlockProcessingException.class);
    }

    @Test
    void processOperationsNoValidation_withRegistrations_shouldAppendPendingCommitment()
        throws Exception {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        final Bytes32 commitment = dataStructureUtil.randomBytes32();
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(stateWithValidator, validatorKeyPair, 1, commitment);

        final BeaconBlockBody body =
            createBlockBody(BLSSignature.infinity(), Bytes32.ZERO, registration);

        final MutableBeaconStateEip8321 mutableState = stateWithValidator.createWritableCopy();
        blockProcessor.processOperationsWithSignatureVerifier(
            mutableState, body, IndexedAttestationCache.NOOP, () -> null, UInt64.ZERO,
            BLSSignatureVerifier.SIMPLE);

        final UInt64 expectedActivationEpoch =
            spec.computeEpochAtSlot(mutableState.getSlot())
                .plus(
                    spec.getGenesisSpecConfig()
                        .toVersionEip8321()
                        .orElseThrow()
                        .getCommitmentRegistrationDelay());

        assertThat(mutableState.getPendingRandaoCommitments()).hasSize(1);
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getValidatorIndex())
            .isEqualTo(UInt64.valueOf(1));
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getCommitment())
            .isEqualTo(commitment);
        assertThat(mutableState.getPendingRandaoCommitments().get(0).getActivationEpoch())
            .isEqualTo(expectedActivationEpoch);
    }

    @Test
    void processOperationsNoValidation_invalidRegistration_shouldThrowBlockProcessingException() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BLSKeyPair wrongKeyPair = BLSTestUtil.randomKeyPair(101);
        final BeaconStateEip8321 stateWithValidator = setValidatorPubKey(state, 1, validatorKeyPair);

        final SignedRandaoCommitmentRegistration badRegistration =
            createSignedRegistration(
                stateWithValidator, wrongKeyPair, 1, dataStructureUtil.randomBytes32());

        final BeaconBlockBody body =
            createBlockBody(BLSSignature.infinity(), Bytes32.ZERO, badRegistration);

        final MutableBeaconStateEip8321 mutableState = stateWithValidator.createWritableCopy();

        assertThatThrownBy(
            () ->
                blockProcessor.processOperationsWithSignatureVerifier(
                    mutableState, body, IndexedAttestationCache.NOOP, () -> null, UInt64.ZERO,
                    BLSSignatureVerifier.SIMPLE))
            .isInstanceOf(BlockProcessingException.class)
            .hasMessageContaining("RandaoCommitmentRegistration signature is invalid");
        assertThat(mutableState.getPendingRandaoCommitments())
            .containsExactlyElementsOf(stateWithValidator.getPendingRandaoCommitments());
    }

    @Test
    void processOperationsNoValidation_unknownValidator_shouldRejectWithoutPending() {
        final BeaconStateEip8321 state = createStateWithProposer(proposerKeyPair, Bytes32.ZERO);
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(
                state, BLSTestUtil.randomKeyPair(201), state.getValidators().size(),
                dataStructureUtil.randomBytes32());
        assertOperationRejected(state, "Invalid validator index", registration);
    }

    @Test
    void processOperationsNoValidation_duplicateRegistration_shouldRejectWithoutPending() {
        final BLSKeyPair key = BLSTestUtil.randomKeyPair(202);
        final BeaconStateEip8321 state =
            setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, key);
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(state, key, 1, dataStructureUtil.randomBytes32());
        assertOperationRejected(
            state, "Duplicated RandaoCommitmentRegistration", registration, registration);
    }

    @Test
    void processOperationsNoValidation_existingPendingRegistration_shouldReject() {
        final BLSKeyPair key = BLSTestUtil.randomKeyPair(203);
        final PendingRandaoCommitment pending =
            new PendingRandaoCommitment(UInt64.ONE, dataStructureUtil.randomBytes32(), UInt64.ONE);
        final BeaconStateEip8321 state =
            setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, key)
                .updatedEip8321(mutable -> mutable.getPendingRandaoCommitments().append(pending));
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(state, key, 1, dataStructureUtil.randomBytes32());
        assertOperationRejected(state, "already has a pending registration", registration);
    }

    @Test
    void processUnsignedBlock_passesSuppliedVerifierToRegistration() throws Exception {
        final Spec spec = TestSpecFactory.createMinimalWithEip8321ForkEpoch(UInt64.ONE);
        final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault(16, spec);
        final ChainBuilder chainBuilder = storageSystem.chainBuilder();
        storageSystem.chainUpdater().initializeGenesis();
        final SignedBlockAndState parent = storageSystem.chainUpdater().advanceChainUntil(2);
        final UInt64 slot = spec.computeStartSlotAtEpoch(UInt64.ONE);
        final BlockProcessorEip8321 blockProcessor =
            (BlockProcessorEip8321) spec.getBlockProcessor(slot);
        final BeaconState preState = spec.processSlots(parent.getState(), slot);
        final BLSKeyPair key = chainBuilder.getValidatorKeys().get(1);
        final Bytes32 commitment = dataStructureUtil.randomBytes32();
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(preState, key, 1, commitment);
        final BeaconBlock block =
            withRegistration(chainBuilder.generateBlockAtSlot(slot).getBlock().getMessage(), registration);
        final BLSSignatureVerifier verifier = mock(BLSSignatureVerifier.class);
        when(verifier.verify(any(BLSPublicKey.class), any(), any())).thenReturn(true);

        final BeaconStateEip8321 postState =
            BeaconStateEip8321.required(
                blockProcessor.processUnsignedBlock(
                    preState, block, IndexedAttestationCache.NOOP, verifier, Optional.empty()));

        verify(verifier).verify(eq(key.getPublicKey()), any(), eq(registration.getSignature()));
        assertThat(postState.getPendingRandaoCommitments()).hasSize(1);
        assertThat(postState.getPendingRandaoCommitments().get(0).getValidatorIndex())
            .isEqualTo(UInt64.ONE);
        assertThat(postState.getPendingRandaoCommitments().get(0).getCommitment())
            .isEqualTo(commitment);
        assertThat(BeaconStateEip8321.required(preState).getPendingRandaoCommitments()).isEmpty();
    }

    @Test
    void processBlock_parentDepositIsProcessedBeforeNewValidatorRegistration() throws Exception {
        final Spec spec = TestSpecFactory.createMinimalWithEip8321ForkEpoch(UInt64.ONE);
        final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault(16, spec);
        final ChainBuilder chainBuilder = storageSystem.chainBuilder();
        storageSystem.chainUpdater().initializeGenesis();
        final SignedBlockAndState parent = storageSystem.chainUpdater().advanceChainUntil(2);
        final UInt64 slot = spec.computeStartSlotAtEpoch(UInt64.ONE);
        final BlockProcessorEip8321 processor = (BlockProcessorEip8321) spec.getBlockProcessor(slot);
        final BeaconStateEip8321 originalState =
            BeaconStateEip8321.required(spec.processSlots(parent.getState(), slot));
        final BeaconBlock originalBlock = chainBuilder.generateBlockAtSlot(slot).getBlock().getMessage();
        final BeaconBlockBodyEip8321 originalBody = BeaconBlockBodyEip8321.required(originalBlock.getBody());
        final DepositRequest deposit = dataStructureUtil.randomDepositRequestWithValidSignature(UInt64.valueOf(123));
        final ExecutionRequests requests =
            ((ExecutionRequestsSchema<?>) originalBody.getParentExecutionRequests().getSchema())
                .createBuilder().deposits(List.of(deposit)).build();
        final ExecutionPayloadBid parentBid = originalState.getLatestExecutionPayloadBid();
        final List<SszData> bidFields = new ArrayList<>();
        for (int i = 0; i < parentBid.size(); i++) {
            bidFields.add(parentBid.get(i));
        }
        bidFields.set(2, SszBytes32.of(originalBody.getSignedExecutionPayloadBid().getMessage().getParentBlockHash()));
        bidFields.set(11, SszBytes32.of(requests.hashTreeRoot()));
        final BeaconStateEip8321 preState = originalState.updatedEip8321(
            state -> state.setLatestExecutionPayloadBid(parentBid.getSchema().createFromFieldValues(bidFields)));
        final int validatorCount = preState.getValidators().size();
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(preState, BLSTestUtil.randomKeyPair(1002), validatorCount,
                dataStructureUtil.randomBytes32());
        final BLSKeyPair existingKey = chainBuilder.getValidatorKeys().get(1);
        final SignedRandaoCommitmentRegistration existingRegistration =
            createSignedRegistration(preState, existingKey, 1, dataStructureUtil.randomBytes32());
        final List<SszData> bodyFields = new ArrayList<>();
        for (int i = 0; i < originalBody.size(); i++) {
            bodyFields.add(originalBody.get(i));
        }
        bodyFields.set(12, requests);
        bodyFields.set(14, createRegistrationsList(existingRegistration, registration));
        final BeaconBlock block = new BeaconBlock(
            originalBlock.getSchema(), slot, originalBlock.getProposerIndex(),
            originalBlock.getParentRoot(), originalBlock.getStateRoot(),
            originalBody.getSchema().createFromFieldValues(bodyFields));
        final MutableBeaconStateEip8321 candidate = preState.createWritableCopy();
        final int pendingDeposits = candidate.getPendingDeposits().size();
        final BLSSignatureVerifier verifier = mock(BLSSignatureVerifier.class);
        when(verifier.verify(any(BLSPublicKey.class), any(), any()))
            .thenAnswer(invocation -> {
                assertThat(candidate.getPendingDeposits()).hasSize(pendingDeposits + 1);
                return true;
            });

        assertThat(preState.getLatestExecutionPayloadBid().getExecutionRequestsRoot())
            .isEqualTo(requests.hashTreeRoot());
        assertThatThrownBy(() -> processor.processBlock(
            candidate, block, IndexedAttestationCache.NOOP, verifier, Optional.empty()))
            .isInstanceOf(BlockProcessingException.class)
            .hasMessageContaining("Invalid validator index");
        verify(verifier).verify(eq(existingKey.getPublicKey()), any(), eq(existingRegistration.getSignature()));
        assertThat(candidate.getPendingDeposits()).hasSize(pendingDeposits + 1);
        assertThat(candidate.getPendingDeposits().get(pendingDeposits).getPublicKey()).isEqualTo(deposit.getPubkey());
        assertThat(candidate.getPendingDeposits().get(pendingDeposits).getSlot()).isEqualTo(slot);
        assertThat(candidate.getValidators()).hasSize(validatorCount);
        assertThat(candidate.getRandaoCommitments()).hasSize(validatorCount);
        assertThat(candidate.getPendingRandaoCommitments()).isEmpty();

        bodyFields.set(14, createRegistrationsList(existingRegistration));
        final BeaconBlock validBlock = new BeaconBlock(
            originalBlock.getSchema(), slot, originalBlock.getProposerIndex(),
            originalBlock.getParentRoot(), originalBlock.getStateRoot(),
            originalBody.getSchema().createFromFieldValues(bodyFields));
        final BeaconStateEip8321 postState = BeaconStateEip8321.required(
            processor.processUnsignedBlock(preState, validBlock, IndexedAttestationCache.NOOP,
                BLSSignatureVerifier.NOOP, Optional.empty()));
        assertThat(postState.getPendingDeposits()).hasSize(pendingDeposits + 1);
        assertThat(postState.getValidators()).hasSize(validatorCount);
        assertThat(postState.getPendingRandaoCommitments()).hasSize(1);
        assertThat(postState.getPendingRandaoCommitments().get(0).getValidatorIndex())
            .isEqualTo(UInt64.ONE);
    }

    private BeaconBlock withRegistration(
        final BeaconBlock original, final SignedRandaoCommitmentRegistration registration) {
        final BeaconBlockBodyEip8321 body = BeaconBlockBodyEip8321.required(original.getBody());
        final List<SszData> fields = new ArrayList<>();
        for (int i = 0; i < body.size(); i++) {
            fields.add(body.get(i));
        }
        fields.set(14, createRegistrationsList(registration));
        return new BeaconBlock(
            original.getSchema(), original.getSlot(), original.getProposerIndex(),
            original.getParentRoot(), original.getStateRoot(),
            body.getSchema().createFromFieldValues(fields));
    }

    @Test
    void processAndValidateBlock_rejectsInvalidRegistrationAtBatchFinalization() throws Exception {
        final Spec spec = TestSpecFactory.createMinimalWithEip8321ForkEpoch(UInt64.ONE);
        final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault(16, spec);
        final ChainBuilder chainBuilder = storageSystem.chainBuilder();
        storageSystem.chainUpdater().initializeGenesis();
        final SignedBlockAndState parent = storageSystem.chainUpdater().advanceChainUntil(2);
        final UInt64 slot = spec.computeStartSlotAtEpoch(UInt64.ONE);
        final BlockProcessorEip8321 blockProcessor =
            (BlockProcessorEip8321) spec.getBlockProcessor(slot);
        final BeaconState preState = spec.processSlots(parent.getState(), slot);
        final Bytes32 preStateRoot = preState.hashTreeRoot();
        final SignedRandaoCommitmentRegistration invalidRegistration =
            createSignedRegistration(preState, BLSTestUtil.randomKeyPair(1001), 1,
                dataStructureUtil.randomBytes32());
        final BeaconBlock block =
            withRegistration(chainBuilder.generateBlockAtSlot(slot).getBlock().getMessage(),
                invalidRegistration);
        final BatchSignatureVerifierImpl verifier = new BatchSignatureVerifierImpl();
        final BeaconState candidate =
            blockProcessor.processUnsignedBlock(
                preState, block, IndexedAttestationCache.NOOP, verifier, Optional.empty());
        assertThat(BeaconStateEip8321.required(candidate).getPendingRandaoCommitments()).hasSize(1);
        assertThat(verifier.batchVerify()).isFalse();

        final BeaconBlock rootedBlock = block.withStateRoot(candidate.hashTreeRoot());
        final ForkInfo forkInfo = new ForkInfo(preState.getFork(), preState.getGenesisValidatorsRoot());
        final BLSSignature blockSignature =
            chainBuilder.sign(rootedBlock.getProposerIndex().intValue(),
                signer -> signer.signBlock(rootedBlock, forkInfo));
        final SignedBeaconBlock signedBlock = SignedBeaconBlock.create(spec, rootedBlock, blockSignature);
        final BatchSignatureVerifierImpl fullBlockVerifier = new BatchSignatureVerifierImpl();
        final BeaconState provisional =
            blockProcessor.processAndValidateBlock(
                signedBlock, preState, IndexedAttestationCache.NOOP, fullBlockVerifier, Optional.empty());
        assertThat(provisional.hashTreeRoot()).isEqualTo(rootedBlock.getStateRoot());
        assertThat(BeaconStateEip8321.required(provisional).getPendingRandaoCommitments()).hasSize(1);
        assertThat(fullBlockVerifier.batchVerify()).isFalse();

        assertThatThrownBy(
                () -> blockProcessor.processAndValidateBlock(
                    signedBlock, preState, IndexedAttestationCache.NOOP, Optional.empty()))
            .hasMessageContaining("Batch signature verification failed");
        assertThat(preState.hashTreeRoot()).isEqualTo(preStateRoot);
        assertThat(BeaconStateEip8321.required(preState).getPendingRandaoCommitments()).isEmpty();
    }

    @Test
    void processOperations_invalidRegistrationIsProvisionalUntilBatchVerification()
        throws BlockProcessingException {
        final BLSKeyPair validatorKeyPair = BLSTestUtil.randomKeyPair(100);
        final BeaconStateEip8321 state =
            setValidatorPubKey(createStateWithProposer(proposerKeyPair, Bytes32.ZERO), 1, validatorKeyPair);
        final Bytes32 commitment = dataStructureUtil.randomBytes32();
        final SignedRandaoCommitmentRegistration registration =
            createSignedRegistration(state, BLSTestUtil.randomKeyPair(101), 1, commitment);
        final MutableBeaconStateEip8321 candidate = state.createWritableCopy();
        final BatchSignatureVerifierImpl verifier = new BatchSignatureVerifierImpl();

        blockProcessor.processOperationsWithSignatureVerifier(
            candidate, createBlockBody(BLSSignature.infinity(), Bytes32.ZERO, registration),
            IndexedAttestationCache.NOOP, () -> null, UInt64.ZERO, verifier);

        assertThat(candidate.getPendingRandaoCommitments()).hasSize(1);
        assertThat(candidate.getPendingRandaoCommitments().get(0).getCommitment()).isEqualTo(commitment);
        assertThat(verifier.batchVerify()).isFalse();
        assertThat(state.getPendingRandaoCommitments()).isEmpty();

        final MutableBeaconStateEip8321 validCandidate = state.createWritableCopy();
        final BatchSignatureVerifierImpl validVerifier = new BatchSignatureVerifierImpl();
        final SignedRandaoCommitmentRegistration validRegistration =
            createSignedRegistration(state, validatorKeyPair, 1, commitment);
        blockProcessor.processOperationsWithSignatureVerifier(
            validCandidate, createBlockBody(BLSSignature.infinity(), Bytes32.ZERO, validRegistration),
            IndexedAttestationCache.NOOP, () -> null, UInt64.ZERO, validVerifier);
        assertThat(validCandidate.getPendingRandaoCommitments()).hasSize(1);
        assertThat(validVerifier.batchVerify()).isTrue();
    }

    private void assertOperationRejected(
        final BeaconStateEip8321 state, final String reason,
        final SignedRandaoCommitmentRegistration... registrations) {
        final MutableBeaconStateEip8321 mutableState = state.createWritableCopy();
        final BeaconBlockBody body =
            createBlockBody(BLSSignature.infinity(), Bytes32.ZERO, registrations);
        assertThatThrownBy(
                () -> blockProcessor.processOperationsWithSignatureVerifier(
                    mutableState, body, IndexedAttestationCache.NOOP, () -> null, UInt64.ZERO,
                    BLSSignatureVerifier.SIMPLE))
            .isInstanceOf(BlockProcessingException.class)
            .hasMessageContaining(reason);
        assertThat(mutableState.getPendingRandaoCommitments())
            .containsExactlyElementsOf(state.getPendingRandaoCommitments());
    }

    private BeaconStateEip8321 setValidatorPubKey(
        final BeaconStateEip8321 state, final int validatorIndex, final BLSKeyPair keyPair) {
        return setValidatorPubKey(state, validatorIndex, keyPair.getPublicKey());
    }

    private BeaconStateEip8321 setValidatorPubKey(
        final BeaconStateEip8321 state, final int validatorIndex, final BLSPublicKey publicKey) {
        return state.updatedEip8321(
            mutableState -> {
                final Validator current = mutableState.getValidators().get(validatorIndex);
                final Validator updated =
                    new Validator(
                        publicKey,
                        current.getWithdrawalCredentials(),
                        current.getEffectiveBalance(),
                        current.isSlashed(),
                        current.getActivationEligibilityEpoch(),
                        current.getActivationEpoch(),
                        current.getExitEpoch(),
                        current.getWithdrawableEpoch());
                mutableState.getValidators().set(validatorIndex, updated);
            });
    }

    private SignedRandaoCommitmentRegistration createSignedRegistration(
        final BeaconState state,
        final BLSKeyPair keyPair,
        final int validatorIndex,
        final Bytes32 commitment) {
        final RandaoCommitmentRegistration registration =
            new RandaoCommitmentRegistration(UInt64.valueOf(validatorIndex), commitment);
        final Bytes32 domain =
            spec.getGenesisSpec()
                .miscHelpers()
                .computeDomain(
                    Domain.DOMAIN_RANDAO_COMMITMENT_REGISTRATION, state.getGenesisValidatorsRoot());
        final Bytes signingRoot =
            spec.getGenesisSpec().miscHelpers().computeSigningRoot(registration, domain);
        final BLSSignature signature = BLS.sign(keyPair.getSecretKey(), signingRoot);
        return new SignedRandaoCommitmentRegistration(registration, signature);
    }

    private SszList<SignedRandaoCommitmentRegistration> createRegistrationsList(
        final SignedRandaoCommitmentRegistration... registrations) {
        final BeaconBlockBodySchemaEip8321<?> schema =
            (BeaconBlockBodySchemaEip8321<?>)
                spec.getGenesisSchemaDefinitions().getBeaconBlockBodySchema();
        return schema.getRandaoCommitmentRegistrationsSchema().of(registrations);
    }

    private BeaconStateEip8321 createStateWithProposer(
        final BLSKeyPair proposerKeyPair, final Bytes32 proposerCommitment) {
        final Spec spec = TestSpecFactory.createMinimalGloas();
        final DataStructureUtil gloasUtil = new DataStructureUtil(spec);
        final BeaconState baseState = gloasUtil.randomBeaconStateWithActiveValidators(16, UInt64.ZERO);
        final int proposerIndex = spec.getBeaconProposerIndex(baseState, UInt64.ZERO);

        final BeaconState updatedBaseState =
            baseState.updated(
                mutableState -> {
                    final Validator currentProposer = mutableState.getValidators().get(proposerIndex);
                    final Validator updatedProposer =
                        new Validator(
                            proposerKeyPair.getPublicKey(),
                            currentProposer.getWithdrawalCredentials(),
                            currentProposer.getEffectiveBalance(),
                            currentProposer.isSlashed(),
                            currentProposer.getActivationEligibilityEpoch(),
                            currentProposer.getActivationEpoch(),
                            currentProposer.getExitEpoch(),
                            currentProposer.getWithdrawableEpoch());
                    mutableState.getValidators().set(proposerIndex, updatedProposer);
                });

        final BeaconStateEip8321 upgradedState =
            (BeaconStateEip8321)
                this.spec.getGenesisSpec().getStateUpgrade().orElseThrow().upgrade(updatedBaseState);

        if(proposerCommitment.isZero()) {
            return upgradedState;
        }

        return upgradedState.updatedEip8321(
            mutableEip8321 -> {
                mutableEip8321
                    .getRandaoCommitments()
                    .set(proposerIndex, SszBytes32.of(proposerCommitment));
            });
    }

    private BeaconBlock createBlock(
        final UInt64 slot,
        final UInt64 proposerIndex,
        final BLSSignature randaoReveal,
        final Bytes32 hashChainReveal,
        final SignedRandaoCommitmentRegistration... registration) {
        final BeaconBlockBody body = createBlockBody(randaoReveal, hashChainReveal, registration);
        return new BeaconBlock(
            spec.getGenesisSchemaDefinitions().getBeaconBlockSchema(),
            slot,
            proposerIndex,
            dataStructureUtil.randomBytes32(),
            dataStructureUtil.randomBytes32(),
            body);
    }

    private BeaconBlockBody createBlockBody(
        final BLSSignature randaoReveal,
        final Bytes32 hashChainReveal,
        final SignedRandaoCommitmentRegistration... registration) {
        final BeaconBlockBodySchemaEip8321<?> schema =
            (BeaconBlockBodySchemaEip8321<?>)
                spec.getGenesisSchemaDefinitions().getBeaconBlockBodySchema();
        return (BeaconBlockBodyEip8321)
            schema
                .createBlockBody(
                    builder -> {
                        final BeaconBlockBodyBuilderEip8321 eip8321Builder =
                            (BeaconBlockBodyBuilderEip8321) builder;
                        eip8321Builder
                            .randaoReveal(randaoReveal)
                            .eth1Data(dataStructureUtil.randomEth1Data())
                            .graffiti(Bytes32.ZERO)
                            .attestations(
                                dataStructureUtil.randomSszList(
                                    schema.getAttestationsSchema(),
                                    () -> dataStructureUtil.randomAttestation(UInt64.ZERO),
                                    0))
                            .proposerSlashings(
                                dataStructureUtil.randomSszList(
                                    schema.getProposerSlashingsSchema(),
                                    dataStructureUtil::randomProposerSlashing,
                                    0))
                            .attesterSlashings(
                                dataStructureUtil.randomSszList(
                                    schema.getAttesterSlashingsSchema(),
                                    () -> dataStructureUtil.randomAttesterSlashing(UInt64.ZERO),
                                    0))
                            .deposits(schema.getDepositsSchema().of())
                            .voluntaryExits(
                                dataStructureUtil.randomSszList(
                                    schema.getVoluntaryExitsSchema(),
                                    dataStructureUtil::randomSignedVoluntaryExit,
                                    0))
                            .syncAggregate(dataStructureUtil.randomSyncAggregate())
                            .blsToExecutionChanges(schema.getBlsToExecutionChangesSchema().of())
                            .signedExecutionPayloadBid(
                                dataStructureUtil.randomSignedExecutionPayloadBid())
                            .payloadAttestations(
                                dataStructureUtil.randomSszList(
                                    schema.getPayloadAttestationsSchema(),
                                    dataStructureUtil::randomPayloadAttestation,
                                    0))
                            .parentExecutionRequests(dataStructureUtil.randomExecutionRequests());
                        eip8321Builder.hashChainReveal(hashChainReveal);
                        if(registration.length > 0) {
                            eip8321Builder.randaoCommitmentRegistrations(
                                schema.getRandaoCommitmentRegistrationsSchema().of(registration));
                        } else {
                            eip8321Builder.randaoCommitmentRegistrations(
                                schema.getRandaoCommitmentRegistrationsSchema().of());
                        }
                        return SafeFuture.COMPLETE;
                    })
                .join();
    }
}
