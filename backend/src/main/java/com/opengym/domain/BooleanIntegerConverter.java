package com.opengym.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * SQLite no tiene tipo booleano: el esquema guarda 0/1 en columnas INTEGER.
 * Con autoApply se aplica a todos los atributos Boolean sin tocar cada entidad.
 */
@Converter(autoApply = true)
public class BooleanIntegerConverter implements AttributeConverter<Boolean, Integer> {

    @Override
    public Integer convertToDatabaseColumn(Boolean value) {
        if (value == null) {
            return null;
        }
        return value ? 1 : 0;
    }

    @Override
    public Boolean convertToEntityAttribute(Integer value) {
        if (value == null) {
            return null;
        }
        return value != 0;
    }
}
