package com.crowdsiege.api.model.converter;

import com.crowdsiege.api.model.CodedEnum;
import com.crowdsiege.api.model.Game;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter(autoApply = true)
public class GameConverter implements AttributeConverter<Game, Short> {

    @Override
    public Short convertToDatabaseColumn(Game attribute) {
        return attribute == null ? null : attribute.getCode();
    }

    @Override
    public Game convertToEntityAttribute(Short dbData) {
        return dbData == null ? null : CodedEnum.fromCode(Game.class, dbData);
    }
}
