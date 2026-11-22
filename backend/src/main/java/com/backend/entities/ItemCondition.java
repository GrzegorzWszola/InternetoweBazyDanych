package com.backend.entities;

/**
 * Current physical condition of a single equipment unit (wear and tear).
 * Technical specification of the model is kept separately in EquipmentModel.specs.
 */
public enum ItemCondition {
    NEW,
    GOOD,
    WORN,
    DAMAGED
}
