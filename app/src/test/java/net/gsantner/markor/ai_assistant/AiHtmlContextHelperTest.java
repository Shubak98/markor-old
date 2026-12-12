package net.gsantner.markor.ai_assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

import java.util.List;

public class AiHtmlContextHelperTest {
    @Test
    public void extractsAndGroupsScriptQuizQuestionsByTopic() {
        final String html = "<script>\n"
                + "const questions = [\n"
                + "  // Object keys are intentionally unquoted.\n"
                + "  { q: 'Which ocean is largest?', options: ['Atlantic', `Pacific`], "
                + "answer: 1, explanation: 'It covers the greatest area.\\nImportant fact.', "
                + "topic: 'Geography', },\n"
                + "  { prompt: \"What is the capital of Japan?\", choices: ['Kyoto', 'Tokyo'], "
                + "correctAnswer: 'Tokyo', reason: 'Tokyo is the current capital.' },\n"
                + "];\n"
                + "</script>";

        final List<MarkdownSectionParser.Section> sections =
                AiHtmlContextHelper.parseHtmlSections(html);
        final String studyText = AiHtmlContextHelper.extractReadableStudyText(html);
        final List<AiHtmlContextHelper.QuizQuestion> questions =
                AiHtmlContextHelper.extractQuizQuestionsFromScript(html);

        assertThat(sections).hasSize(4);
        assertThat(questions).hasSize(2);
        assertThat(sections.get(0).getTitle()).isEqualTo("Topic: Geography");
        assertThat(sections.get(0).hasChildren()).isTrue();
        assertThat(sections.get(1).getTitle()).startsWith("Q1: Which ocean");
        assertThat(sections.get(1).getParentIndex()).isEqualTo(0);
        assertThat(sections.get(3).getContent())
                .contains("Question: What is the capital of Japan?")
                .contains("Options:")
                .contains("Correct Answer: Tokyo")
                .contains("Explanation: Tokyo is the current capital.");
        assertThat(studyText)
                .contains("Question: Which ocean is largest?")
                .contains("Correct Answer: Pacific")
                .contains("Explanation: It covers the greatest area.\nImportant fact.")
                .doesNotContain("const questions");
        assertThat(AiHtmlContextHelper.getDetectedQuizSchemaHint(html))
                .contains("variable `questions`")
                .contains("total questions 2")
                .contains("questions array lines 2-6");
    }

    @Test
    public void groupsFlatScriptQuizQuestionsIntoSelectableBatches() {
        final String html = "<script>\n"
                + "let bank = [\n"
                + " { title: 'First prompt?', a: 'One', b: 'Two', c: 'Three', d: 'Four', "
                + "correctIndex: 2, solution: 'Three is correct.' },\n"
                + " { stem: `Second prompt?`, options: ['Yes', 'No'], ans: 'A' },\n"
                + "];\n"
                + "</script>";

        final List<MarkdownSectionParser.Section> sections =
                AiHtmlContextHelper.parseHtmlSections(html);

        assertThat(sections).hasSize(3);
        assertThat(sections.get(0).getTitle()).isEqualTo("Questions 1-2");
        assertThat(sections.get(0).hasChildren()).isTrue();
        assertThat(sections.get(1).getTitle()).startsWith("Q1: First prompt?");
        assertThat(sections.get(1).getContent())
                .contains("Options:")
                .contains("Correct Answer: Three")
                .contains("Explanation: Three is correct.");
        assertThat(sections.get(2).getContent()).contains("Correct Answer: One");
    }

    @Test
    public void extractsQuizCardsAndSemanticArticleHeadings() {
        final String cards = "<div class='quiz-card'>"
                + "<div class='question'>Which planet is known as the Red Planet?</div>"
                + "<p>A. Venus</p><p>B. Mars</p>"
                + "<p>Correct Answer: B. Mars</p>"
                + "<p>Explanation: Iron oxide gives Mars its color.</p>"
                + "</div><div class='quiz-card'>"
                + "<p>Question 2: How many moons does Mars have?</p>"
                + "<p>A) One</p><p>B) Two</p></div>";

        final List<MarkdownSectionParser.Section> cardSections =
                AiHtmlContextHelper.parseHtmlSections(cards);
        assertThat(cardSections).hasSize(3);
        assertThat(cardSections.get(0).getTitle()).isEqualTo("Questions 1-2");
        assertThat(cardSections.get(1).getContent())
                .contains("Question: Which planet is known as the Red Planet?")
                .contains("Correct Answer: B. Mars")
                .contains("Explanation: Iron oxide gives Mars its color.");

        final String article = "<article><h1>Marine Biology</h1>"
                + "<h2>Coral Reefs</h2><p>Reefs support diverse life.</p>"
                + "<h3>Threats</h3><p>Warming affects coral.</p></article>";
        final List<MarkdownSectionParser.Section> articleSections =
                AiHtmlContextHelper.parseHtmlSections(article);
        assertThat(articleSections).extracting(MarkdownSectionParser.Section::getTitle)
                .containsExactly("Marine Biology", "Coral Reefs", "Threats");
    }

    @Test
    public void alwaysReturnsReadableFallbackSectionsForUnstructuredHtml() {
        final List<MarkdownSectionParser.Section> sections = AiHtmlContextHelper.parseHtmlSections(
                "<div>Plain text without headings or semantic classes.</div>");

        assertThat(sections).isNotEmpty();
        assertThat(sections.get(0).getTitle()).isEqualTo("Part 1");
        assertThat(sections.get(0).getContent())
                .contains("Plain text without headings or semantic classes.");
    }
}
