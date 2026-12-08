/*
 * Copyright (c) 2026 Consensys Incorporated. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package tech.pegasys.teku.spec.logic.versions.bellatrix.block;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tech.pegasys.teku.bls.BLSSignatureVerifier;
import tech.pegasys.teku.infrastructure.crypto.Hash;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.SpecMilestone;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.cache.IndexedAttestationCache;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBeaconBlock;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBlockAndState;
import tech.pegasys.teku.spec.datastructures.operations.ProposerSlashing;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.generator.ChainBuilder;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;
import tech.pegasys.teku.storage.storageSystem.StorageSystem;

class BlockProcessorGloasSuccessorsTest {

  @ParameterizedTest
  @EnumSource(value = SpecMilestone.class, names = {"GLOAS", "HEZE"})
  void processBlock_preservesLegacyRandaoAndProcessesProposerSlashing(
      final SpecMilestone milestone) throws Exception {
    final Spec spec =
        milestone == SpecMilestone.GLOAS
            ? TestSpecFactory.createMinimalGloas()
            : TestSpecFactory.createMinimalHeze();
    final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault(16, spec);
    final ChainBuilder chainBuilder = storageSystem.chainBuilder();
    storageSystem.chainUpdater().initializeGenesis();
    final SignedBlockAndState parent = storageSystem.chainUpdater().advanceChainUntil(2);
    final UInt64 slot = UInt64.valueOf(3);
    final BeaconState preState = spec.processSlots(parent.getState(), slot);
    final ProposerSlashing slashing = chainBuilder.createProposerSlashingForAttestation(parent);
    final int slashedIndex = slashing.getHeader1().getMessage().getProposerIndex().intValue();
    final SignedBeaconBlock block =
        chainBuilder
            .generateBlockAtSlot(3, ChainBuilder.BlockOptions.create().addProposerSlashing(slashing))
            .getBlock();
    final UInt64 epoch = spec.getCurrentEpoch(preState);
    final Bytes32 expectedMix =
        spec.getRandaoMix(preState, epoch)
            .xor(Hash.sha256(block.getMessage().getBody().getRandaoReveal().toSSZBytes()));

    assertThat(preState.getValidators().get(slashedIndex).isSlashed()).isFalse();
    final BeaconState postState =
        spec.getBlockProcessor(slot)
            .processUnsignedBlock(
                preState,
                block.getMessage(),
                IndexedAttestationCache.NOOP,
                BLSSignatureVerifier.NOOP,
                Optional.empty());

    assertThat(postState.getValidators().get(slashedIndex).isSlashed()).isTrue();
    assertThat(spec.getRandaoMix(postState, epoch)).isEqualTo(expectedMix);
  }
}