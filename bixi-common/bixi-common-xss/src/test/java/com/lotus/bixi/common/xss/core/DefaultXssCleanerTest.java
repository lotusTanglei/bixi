package com.lotus.bixi.common.xss.core;

import com.lotus.bixi.common.xss.config.BixiXssProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultXssCleanerTest {

	private final DefaultXssCleaner cleaner = new DefaultXssCleaner(new BixiXssProperties());

	@Test
	void javascriptUrlsWithWhitespaceOrControlCharactersAreRemoved() {
		String[] payloads = {
			"<a href=\" javascript:alert(1)\">x</a>",
			"<a href=\"\tjavascript:alert(1)\">x</a>",
			"<a href=\"\njavascript:alert(1)\">x</a>",
			"<a href=\"&#09;javascript:alert(1)\">x</a>",
			"<a href=\"&#x0A;javascript:alert(1)\">x</a>",
			"<img src=\" javascript:alert(1)\">"
		};
		for (String payload : payloads) {
			String cleaned = cleaner.clean(payload, XssType.JACKSON);
			assertThat(cleaned.toLowerCase()).as(payload).doesNotContain("javascript");
		}
	}

	@Test
	void doubleEncodedJavascriptSchemeDoesNotSurviveTheUnescapeRound() {
		String cleaned = cleaner.clean("<a href=\"&amp;#106;avascript:alert(1)\">x</a>", XssType.FORM);
		assertThat(cleaned.toLowerCase()).doesNotContain("javascript");
		assertThat(cleaned).doesNotContain("&#106;");
	}

	@Test
	void escapedScriptMarkupDoesNotBecomeRawHtmlAfterCleaning() {
		String cleaned = cleaner.clean("&lt;script&gt;alert(1)&lt;/script&gt;", XssType.FORM);
		assertThat(cleaned.toLowerCase()).doesNotContain("<script");
		assertThat(cleaned.toLowerCase()).doesNotContain("</script");
	}

	@Test
	void safeRichTextAndRelativeLinksArePreserved() {
		String rich = cleaner.clean("<p>hello <b>world</b></p>", XssType.FORM);
		assertThat(rich).contains("<p>").contains("<b>world</b>");

		String link = cleaner.clean("<a href=\"/admin/users\">users</a>", XssType.FORM);
		assertThat(link).contains("href=\"/admin/users\"");
	}
}
