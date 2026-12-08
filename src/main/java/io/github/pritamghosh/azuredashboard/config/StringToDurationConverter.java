/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.config;

import java.time.Duration;

import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/**
 * Converts Spring request parameter strings to {@link Duration} values.
 */
@Component
public class StringToDurationConverter implements Converter<String, Duration> {

    @Override
    public Duration convert(String source) {
        return DurationStyle.detectAndParse(source);
    }
}
