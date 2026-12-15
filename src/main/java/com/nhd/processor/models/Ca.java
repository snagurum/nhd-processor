package com.nhd.processor.models;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class Ca extends LoadCa {
    private String bonus;
    private String split;
}
