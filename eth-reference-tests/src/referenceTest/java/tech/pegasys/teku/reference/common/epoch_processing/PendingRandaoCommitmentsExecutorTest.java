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

package tech.pegasys.teku.reference.common.epoch_processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import org.junit.jupiter.api.Test;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.MutableBeaconState;
import tech.pegasys.teku.spec.logic.common.statetransition.epoch.EpochProcessor;
import tech.pegasys.teku.spec.logic.common.statetransition.epoch.status.ValidatorStatusFactory;

class PendingRandaoCommitmentsExecutorTest {
  @Test
  void registersReferenceTestType() {
    assertThat(
            EpochProcessingTestExecutor.EPOCH_PROCESSING_TEST_TYPES.get(
                "epoch_processing/pending_randao_commitments"))
        .isInstanceOf(EpochProcessingTestExecutor.class);
  }

  @Test
  void delegatesToEpochProcessor() throws Exception {
    final EpochProcessor epochProcessor = mock(EpochProcessor.class);
    final ValidatorStatusFactory validatorStatusFactory = mock(ValidatorStatusFactory.class);
    final MutableBeaconState state = mock(MutableBeaconState.class);

    new EpochProcessingExecutor(epochProcessor, validatorStatusFactory)
        .executeOperation(EpochOperation.PROCESS_PENDING_RANDAO_COMMITMENTS, state);

    verify(epochProcessor).processPendingRandaoCommitments(state);
    verifyNoMoreInteractions(epochProcessor, validatorStatusFactory);
  }
}