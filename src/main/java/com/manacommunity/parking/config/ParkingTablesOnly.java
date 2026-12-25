package com.manacommunity.parking.config;

import org.hibernate.boot.model.relational.Namespace;
import org.hibernate.boot.model.relational.Sequence;
import org.hibernate.mapping.Table;
import org.hibernate.tool.schema.spi.SchemaFilter;
import org.hibernate.tool.schema.spi.SchemaFilterProvider;

/**
 * Limits automatic schema updates to this service's own tables. The user and community tables it
 * reads for login belong to the main service's migrations.
 */
public class ParkingTablesOnly implements SchemaFilterProvider, SchemaFilter {

    @Override
    public boolean includeTable(Table table) {
        String name = table.getName();
        return name.startsWith("parking_") || name.startsWith("ev_") || "domain_event_outbox".equals(name);
    }

    @Override
    public boolean includeNamespace(Namespace namespace) {
        return true;
    }

    @Override
    public boolean includeSequence(Sequence sequence) {
        return false;
    }

    @Override
    public SchemaFilter getCreateFilter() {
        return this;
    }

    @Override
    public SchemaFilter getDropFilter() {
        return this;
    }

    @Override
    public SchemaFilter getTruncatorFilter() {
        return this;
    }

    @Override
    public SchemaFilter getMigrateFilter() {
        return this;
    }

    @Override
    public SchemaFilter getValidateFilter() {
        return this;
    }
}
