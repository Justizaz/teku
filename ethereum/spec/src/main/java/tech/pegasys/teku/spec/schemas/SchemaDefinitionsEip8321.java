package tech.pegasys.teku.spec.schemas;

import tech.pegasys.teku.spec.datastructures.blocks.blockbody.BeaconBlockBodyBuilder;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodyBuilderEip8321;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodySchemaEip8321Impl;
import tech.pegasys.teku.spec.schemas.registry.SchemaRegistry;

import java.util.Optional;

import static com.google.common.base.Preconditions.checkArgument;

public class SchemaDefinitionsEip8321 extends SchemaDefinitionsGloas {

    public SchemaDefinitionsEip8321(final SchemaRegistry schemaRegistry) {
        super(schemaRegistry);
    }

    public static SchemaDefinitionsEip8321 required(final SchemaDefinitions schemaDefinitions) {
        checkArgument(
            schemaDefinitions instanceof SchemaDefinitionsEip8321,
            "Expected definitions of type %s but got %s",
            SchemaDefinitionsEip8321.class,
            schemaDefinitions.getClass());
        return (SchemaDefinitionsEip8321) schemaDefinitions;
    }

    @Override
    public BeaconBlockBodyBuilder createBeaconBlockBodyBuilder() {
        return new BeaconBlockBodyBuilderEip8321(
            (BeaconBlockBodySchemaEip8321Impl) getBeaconBlockBodySchema());
    }

    @Override
    public Optional<SchemaDefinitionsEip8321> toVersionEip8321() {
        return Optional.of(this);
    }
}
