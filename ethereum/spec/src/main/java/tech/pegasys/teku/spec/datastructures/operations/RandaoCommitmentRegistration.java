package tech.pegasys.teku.spec.datastructures.operations;

import org.apache.tuweni.bytes.Bytes32;
import tech.pegasys.teku.infrastructure.ssz.containers.Container2;
import tech.pegasys.teku.infrastructure.ssz.containers.ContainerSchema2;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszUInt64;
import tech.pegasys.teku.infrastructure.ssz.schema.SszPrimitiveSchemas;
import tech.pegasys.teku.infrastructure.ssz.tree.TreeNode;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;

public class RandaoCommitmentRegistration
    extends Container2<RandaoCommitmentRegistration, SszUInt64, SszBytes32> {
    public static final RandaoCommitmentRegistrationSchema SSZ_SCHEMA =
        new RandaoCommitmentRegistrationSchema();

    public RandaoCommitmentRegistration(final UInt64 validatorIndex, final Bytes32 commitment) {
        super(SSZ_SCHEMA, SszUInt64.of(validatorIndex), SszBytes32.of(commitment));
    }

    protected RandaoCommitmentRegistration(
        final RandaoCommitmentRegistrationSchema schema, final TreeNode backingNode) {
        super(schema, backingNode);
    }

    public UInt64 getValidatorIndex() {
        return getField0().get();
    }

    public Bytes32 getCommitment() {
        return getField1().get();
    }

    public static class RandaoCommitmentRegistrationSchema
        extends ContainerSchema2<RandaoCommitmentRegistration, SszUInt64, SszBytes32> {
        public RandaoCommitmentRegistrationSchema() {
            super(
                "RandaoCommitmentRegistration",
                namedSchema("validator_index", SszPrimitiveSchemas.UINT64_SCHEMA),
                namedSchema("commitment", SszPrimitiveSchemas.BYTES32_SCHEMA));
        }

        @Override
        public RandaoCommitmentRegistration createFromBackingNode(final TreeNode node) {
            return new RandaoCommitmentRegistration(this, node);
        }
    }
}
