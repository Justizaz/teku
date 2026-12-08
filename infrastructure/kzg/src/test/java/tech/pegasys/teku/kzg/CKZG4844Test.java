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

package tech.pegasys.teku.kzg;

import static ethereum.ckzg4844.CKZG4844JNI.BYTES_PER_CELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.apache.tuweni.bytes.Bytes;
import org.junit.jupiter.api.Test;

public final class CKZG4844Test extends KZGAbstractTest {
  public CKZG4844Test() {
    super(CKZG4844.getInstance());
  }

  @Test
  void malformedCellAndProofAreRejected() {
    final Bytes blob = getSampleBlob();
    final KZGCommitment commitment = kzg.blobToKzgCommitment(blob);
    final KZGCellAndProof valid = kzg.computeCellsAndProofs(blob).getFirst();
    final KZGCell malformedCell = new KZGCell(Bytes.repeat((byte) 0xff, BYTES_PER_CELL));
    final KZGProof malformedProof =
        KZGProof.fromArray(Bytes.repeat((byte) 0xff, KZGProof.SIZE).toArray());
    assertThat(
            kzg.verifyCellProofBatch(
                List.of(commitment),
                List.of(KZGCellWithColumnId.fromCellAndColumn(valid.cell(), 0)),
                List.of(valid.proof())))
        .isTrue();
    assertThat(
            kzg.verifyCellProofBatch(
                List.of(commitment),
                List.of(KZGCellWithColumnId.fromCellAndColumn(malformedCell, 0)),
                List.of(valid.proof())))
        .isFalse();
    assertThat(
            kzg.verifyCellProofBatch(
                List.of(commitment),
                List.of(KZGCellWithColumnId.fromCellAndColumn(valid.cell(), 0)),
                List.of(malformedProof)))
        .isFalse();
  }

  @Test
  void cellVerificationWithoutTrustedSetupThrows() {
    kzg.freeTrustedSetup();
    assertThatThrownBy(
            () ->
                kzg.verifyCellProofBatch(
                    List.of(getSampleCommitment()),
                    List.of(KZGCellWithColumnId.fromCellAndColumn(KZGCell.ZERO, 0)),
                    List.of(getSampleProof())))
        .isInstanceOf(KZGException.class)
        .hasRootCauseMessage("Trusted Setup is not loaded.");
  }
}
