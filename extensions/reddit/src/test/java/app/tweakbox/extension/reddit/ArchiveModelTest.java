package app.tweakbox.extension.reddit;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

public class ArchiveModelTest {
    @Test
    public void postFlairCarriesTheKindRedditsPostQueryRequires() throws Exception {
        JSONObject text = (JSONObject) ArchiveModel.flair(new JSONObject()
                .put("link_flair_text", "HIGH ENERGY").put("link_flair_type", "text"), "link_flair", false);
        assertEquals("PostFlair", text.getString("__typename"));
        assertEquals("text", text.getString("type"));
        assertEquals("HIGH ENERGY", text.getString("text"));

        JSONObject rich = (JSONObject) ArchiveModel.flair(new JSONObject()
                .put("link_flair_text", "News").put("link_flair_type", "richtext"), "link_flair", false);
        assertEquals("richtext", rich.getString("type"));

        JSONObject unknown = (JSONObject) ArchiveModel.flair(new JSONObject()
                .put("link_flair_text", "News"), "link_flair", false);
        assertEquals("text", unknown.getString("type"));
    }

    @Test
    public void authorFlairKeepsItsOwnShape() throws Exception {
        JSONObject author = (JSONObject) ArchiveModel.flair(new JSONObject()
                .put("author_flair_text", "MAGA").put("author_flair_type", "text"), "author_flair", true);
        assertEquals("AuthorFlair", author.getString("__typename"));
        assertFalse(author.has("type"));
        assertSame(JSONObject.NULL, ArchiveModel.flair(new JSONObject(), "author_flair", true));
    }
}
