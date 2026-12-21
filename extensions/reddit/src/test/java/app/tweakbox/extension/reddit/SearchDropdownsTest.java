package app.tweakbox.extension.reddit;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class SearchDropdownsTest {
    private static SearchDropdowns.Option option(int axis, String label, int index) {
        return new SearchDropdowns.Option(label, SearchDropdowns.behavior(axis) + index, false);
    }

    @Test public void subredditAndAuthorDropdownsBecomePickerChoices() {
        SearchDropdowns.Choices subs = SearchDropdowns.choices(Arrays.asList(option(2, "All subreddits", 0),
                option(2, "r/Alpha", 1), option(2, "r/Beta", 2)));
        assertEquals(PersonalFilters.COMMUNITY_AXIS, subs.axis);
        assertEquals(Arrays.asList("Alpha", "Beta"), subs.names);
        assertEquals(SearchDropdowns.behavior(2) + "0", subs.all);
        SearchDropdowns.Choices authors = SearchDropdowns.choices(Arrays.asList(option(3, "All authors", 0),
                option(3, "u/Sam", 1), option(3, "Ana", 2)));
        assertEquals(PersonalFilters.AUTHOR_AXIS, authors.axis);
        assertEquals(Arrays.asList("Sam", "Ana"), authors.names);
    }

    @Test public void otherDropdownsKeepRedditsSheet() {
        List<SearchDropdowns.Option> types = Arrays.asList(option(0, "All types", 0), option(0, "Text", 1));
        assertNull(SearchDropdowns.choices(types));
        assertNull(SearchDropdowns.choices(Arrays.asList(option(2, "All subreddits", 0))));
        assertNull(SearchDropdowns.choices(null));
        assertNull(SearchDropdowns.choices(Arrays.asList(option(2, "All", 0),
                new SearchDropdowns.Option("r/Other", "native_behavior", false))));
        assertNull(SearchDropdowns.choices(Arrays.asList(option(2, "All", 0), option(3, "u/Sam", 1))));
    }

    @Test public void duplicateAndEmptyLabelsAreSkipped() {
        SearchDropdowns.Choices choices = SearchDropdowns.choices(Arrays.asList(option(2, "All", 0),
                option(2, "r/Alpha", 1), option(2, "r/Alpha", 2), option(2, "r/", 3)));
        assertEquals(Arrays.asList("Alpha"), choices.names);
    }
}
