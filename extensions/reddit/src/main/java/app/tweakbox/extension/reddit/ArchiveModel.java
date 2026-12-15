package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Converts archive records (Reddit's own public JSON shape, as Arctic Shift keeps it) into the GraphQL objects
 * Reddit's app reads, field for field as Reddit's servers send them (ADR 0019). Every recovered surface goes through
 * here, so a recovered feed card, post page or comment is drawn by Reddit's own components exactly like a live one.
 *
 * <p>Pure: no network and no Android types, so every shape is checked in JVM tests.
 */
final class ArchiveModel {
    private ArchiveModel() {}

    private static final DateTimeFormatter ISO = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxx", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final String DEFAULT_AVATAR = "https://www.redditstatic.com/avatars/defaults/v2/avatar_default_%d.png";
    /** Reddit's still-image sizes, by the widths its preview service produces. */
    private static final String[][] STILL_SIZES = {
            {"small", "108"}, {"medium", "216"}, {"large", "320"}, {"xlarge", "640"},
            {"xxlarge", "960"}, {"xxxlarge", "1080"}};

    /** The community a record is shown in, as the archive or Reddit describes it. */
    static final class Where {
        final String id, name, icon, color;
        final boolean nsfw;

        Where(String id, String name, String icon, String color, boolean nsfw) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.color = color;
            this.nsfw = nsfw;
        }

        static Where of(JSONObject record, String icon, String color) {
            String id = record.optString("subreddit_id", "");
            return new Where(id.startsWith("t5_") ? id : null, record.optString("subreddit", ""), icon, color,
                    record.optBoolean("over_18"));
        }
    }

    /** Avatar urls by lower-case username, for authors whose own icon is known. */
    interface Icons {
        String of(String name);
    }

    static final Icons NO_ICONS = name -> null;

    // ---- Shared pieces ----------------------------------------------------------------------------------------------

    static String iso(long epochSeconds) {
        return ISO.format(Instant.ofEpochSecond(epochSeconds));
    }

    /** Reddit's SDUI ids: base64 of {@code Type-t3_id}. */
    static String cellId(String type, String fullname) {
        return Base64.getEncoder().encodeToString((type + "-" + fullname).getBytes(StandardCharsets.UTF_8));
    }

    static String groupId(String fullname) {
        return Base64.getEncoder().encodeToString(fullname.getBytes(StandardCharsets.UTF_8));
    }

    static boolean deletedName(String name) {
        return name == null || name.isEmpty() || "[deleted]".equals(name) || "[removed]".equals(name);
    }

    /** The author's own avatar, else the default avatar Reddit gives accounts without one. */
    static String avatar(String name, Icons icons) {
        String known = deletedName(name) ? null : icons.of(name.toLowerCase(Locale.ROOT));
        if (known != null && !known.isEmpty()) return known;
        int index = deletedName(name) ? 0 : Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), 8);
        return String.format(Locale.ROOT, DEFAULT_AVATAR, index);
    }

    static String url(String raw) {
        if (raw == null) return null;
        String value = raw.trim().replace("&amp;", "&");
        return value.startsWith("https://") || value.startsWith("http://") ? value : null;
    }

    private static Object orNull(Object value) {
        return value == null ? JSONObject.NULL : value;
    }

    private static String rgba(String hex) {
        String value = ActivityCards.validHex(hex);
        if (value == null) return null;
        return value.length() == 7 ? value.toUpperCase(Locale.ROOT) + "FF" : value.toUpperCase(Locale.ROOT);
    }

    static String fullname(JSONObject post) {
        String id = Archive.bare(post.optString("id", null), "t3_");
        return id == null ? null : "t3_" + id;
    }

    static String permalink(JSONObject post) {
        String link = post.optString("permalink", "");
        if (link.startsWith("/r/")) return link;
        String id = Archive.bare(post.optString("id", null), "t3_");
        return "/r/" + post.optString("subreddit", "") + "/comments/" + id + "/";
    }

    private static boolean removed(JSONObject record) {
        return !record.isNull("removed_by_category") && !record.optString("removed_by_category", "").isEmpty();
    }

    private static String text(JSONObject record, String key) {
        if (record == null || record.isNull(key)) return null;
        String value = record.optString(key, "").trim();
        return value.isEmpty() || "null".equals(value) ? null : value;
    }

    // ---- Media ------------------------------------------------------------------------------------------------------

    /** What a post shows, decided the way Reddit decides its own cards. */
    enum Kind { TEXT, IMAGE, GALLERY, VIDEO, EMBED, LINK }

    static Kind kind(JSONObject post) {
        if (gallery(post) != null) return Kind.GALLERY;
        JSONObject video = redditVideo(post);
        if (video != null && url(video.optString("dash_url")) != null) return Kind.VIDEO;
        if (embed(post) != null && preview(post) != null) return Kind.EMBED;
        String hint = post.optString("post_hint", "");
        String link = url(post.optString("url"));
        if ("image".equals(hint) && preview(post) != null) return Kind.IMAGE;
        if (link != null && directImage(link)) return Kind.IMAGE;
        boolean self = post.optBoolean("is_self") || post.optString("domain", "").startsWith("self.");
        if (!self && link != null && !link.contains("/comments/" + Archive.bare(post.optString("id"), "t3_"))) {
            return Kind.LINK;
        }
        return Kind.TEXT;
    }

    private static boolean directImage(String link) {
        String lower = link.toLowerCase(Locale.ROOT);
        int query = lower.indexOf('?');
        if (query >= 0) lower = lower.substring(0, query);
        return lower.contains("://i.redd.it/") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png") || lower.endsWith(".webp");
    }

    private static JSONObject redditVideo(JSONObject post) {
        for (String key : new String[]{"secure_media", "media"}) {
            JSONObject media = post.optJSONObject(key);
            JSONObject video = media == null ? null : media.optJSONObject("reddit_video");
            if (video != null) return video;
        }
        return null;
    }

    private static JSONObject embed(JSONObject post) {
        for (String key : new String[]{"secure_media", "media"}) {
            JSONObject media = post.optJSONObject(key);
            JSONObject oembed = media == null ? null : media.optJSONObject("oembed");
            if (oembed != null && url(oembed.optString("thumbnail_url")) != null) return oembed;
        }
        return null;
    }

    /** The first preview image: {@code {source, resolutions[]}} with url, width and height. */
    private static JSONObject preview(JSONObject post) {
        JSONObject preview = post.optJSONObject("preview");
        JSONArray images = preview == null ? null : preview.optJSONArray("images");
        JSONObject first = images == null || images.length() == 0 ? null : images.optJSONObject(0);
        JSONObject source = first == null ? null : first.optJSONObject("source");
        return source == null || url(source.optString("url")) == null ? null : first;
    }

    /** One image: url, width, height. */
    static final class Image {
        final String url;
        final int width, height;

        Image(String url, int width, int height) {
            this.url = url;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
        }
    }

    /** All sizes of a preview image, smallest first, source last. */
    private static List<Image> sizes(JSONObject image) {
        List<Image> sizes = new ArrayList<>();
        if (image == null) return sizes;
        JSONArray resolutions = image.optJSONArray("resolutions");
        for (int i = 0; resolutions != null && i < resolutions.length(); i++) {
            JSONObject size = resolutions.optJSONObject(i);
            String link = size == null ? null : url(size.optString("url"));
            if (link != null) sizes.add(new Image(link, size.optInt("width"), size.optInt("height")));
        }
        JSONObject source = image.optJSONObject("source");
        String link = source == null ? null : url(source.optString("url"));
        if (link != null) sizes.add(new Image(link, source.optInt("width"), source.optInt("height")));
        return sizes;
    }

    /** The size Reddit's feed uses: the widest at most 1080 px, else the smallest. */
    private static Image feedSize(List<Image> sizes) {
        Image best = null;
        for (Image size : sizes) {
            if (size.width <= 1080 && (best == null || size.width > best.width)) best = size;
        }
        return best != null ? best : sizes.isEmpty() ? null : sizes.get(0);
    }

    /** Gallery pages in order: each the list of its sizes (smallest first) and its mime type. */
    static List<List<Image>> gallery(JSONObject post) {
        JSONObject data = post.optJSONObject("gallery_data");
        JSONObject meta = post.optJSONObject("media_metadata");
        JSONArray items = data == null ? null : data.optJSONArray("items");
        if (items == null || meta == null || items.length() == 0) return null;
        List<List<Image>> pages = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            JSONObject entry = item == null ? null : meta.optJSONObject(item.optString("media_id"));
            if (entry == null || !"valid".equalsIgnoreCase(entry.optString("status", "valid"))) continue;
            List<Image> sizes = new ArrayList<>();
            JSONArray previews = entry.optJSONArray("p");
            for (int p = 0; previews != null && p < previews.length(); p++) {
                JSONObject size = previews.optJSONObject(p);
                String link = size == null ? null : url(size.optString("u"));
                if (link != null) sizes.add(new Image(link, size.optInt("x"), size.optInt("y")));
            }
            JSONObject source = entry.optJSONObject("s");
            String link = source == null ? null : url(source.optString("u", source.optString("gif")));
            if (link != null) sizes.add(new Image(link, source.optInt("x"), source.optInt("y")));
            if (!sizes.isEmpty()) pages.add(sizes);
        }
        return pages.isEmpty() ? null : pages;
    }

    private static JSONObject cellMedia(Image image, boolean obfuscated) throws JSONException {
        return new JSONObject()
                .put("__typename", "CellMediaSource")
                .put("isObfuscated", obfuscated)
                .put("obfuscatedPath", JSONObject.NULL)
                .put("path", image.url)
                .put("size", new JSONObject().put("height", image.height).put("width", image.width));
    }

    private static JSONObject mediaSource(Image image) throws JSONException {
        return new JSONObject()
                .put("__typename", "MediaSource")
                .put("dimensions", new JSONObject().put("height", image.height).put("width", image.width))
                .put("url", image.url);
    }

    /** Reddit's {@code StillMedia}: every named size it has, others null. */
    private static JSONObject still(List<Image> sizes, boolean withAlt) throws JSONException {
        JSONObject still = new JSONObject().put("__typename", "StillMedia");
        if (withAlt) still.put("altText", JSONObject.NULL);
        for (String[] named : STILL_SIZES) {
            Image match = null;
            for (Image size : sizes) if (size.width == Integer.parseInt(named[1])) match = size;
            still.put(named[0], match == null ? JSONObject.NULL : mediaSource(match));
        }
        if (withAlt) {
            still.put("midlarge480", JSONObject.NULL).put("xlargePlus720", JSONObject.NULL);
            Image source = sizes.isEmpty() ? null : sizes.get(sizes.size() - 1);
            still.put("source", source == null ? JSONObject.NULL : mediaSource(source));
        } else {
            still.put("source", JSONObject.NULL);
        }
        return still;
    }

    // ---- Authors ----------------------------------------------------------------------------------------------------

    /** The author block of full posts and comments; {@code null} for a deleted account, as Reddit sends it. */
    static Object redditor(String name, String fullname, Icons icons) throws JSONException {
        if (deletedName(name)) return JSONObject.NULL;
        String id = fullname != null && fullname.matches("t2_[a-z0-9]{1,13}") ? fullname : "t2_0";
        return new JSONObject()
                .put("__typename", "Redditor")
                .put("accountType", "USER")
                .put("attributes", new JSONObject()
                        .put("redditHandleInfo", new JSONObject()
                                .put("displayName", name)
                                .put("prefixedUsername", "u/" + name)
                                .put("username", name))
                        .put("verificationStatus", "NONE"))
                .put("iconSmall", new JSONObject().put("url", avatar(name, icons)))
                .put("id", id)
                .put("isBlocked", false)
                .put("isCakeDayNow", false)
                .put("name", name)
                .put("profile", new JSONObject().put("isNsfw", false))
                .put("profileExemptedExperiments", new JSONArray())
                .put("snoovatarIcon", JSONObject.NULL);
    }

    private static Object flair(JSONObject record, String prefix, boolean author) throws JSONException {
        String text = text(record, prefix + "_text");
        if (text == null) return JSONObject.NULL;
        String background = ActivityCards.validHex(record.optString(prefix + "_background_color", ""));
        String textColor = "light".equalsIgnoreCase(record.optString(prefix + "_text_color")) ? "LIGHT" : "DARK";
        JSONArray rich = new JSONArray().put(new JSONObject().put("e", "text").put("t", text));
        JSONObject template = new JSONObject()
                .put("backgroundColor", orNull(background))
                .put("id", orNull(text(record, prefix + "_template_id")));
        if (!author) template.put("textColor", textColor);
        JSONObject flair = new JSONObject();
        if (author) flair.put("__typename", "AuthorFlair");
        return flair.put("richtext", rich.toString()).put("template", template).put("text", text)
                .put("textColor", textColor);
    }

    // ---- Feed cards -------------------------------------------------------------------------------------------------

    /**
     * A feed card exactly as Reddit's subreddit, profile and home feeds send one: a {@code CellGroup} of a metadata
     * header, title, flair, NSFW/spoiler indicators, the media or preview text, the vote bar and the bottom margin.
     *
     * @param inCommunity the header names the author (a community feed) instead of the community (a profile feed)
     */
    static JSONObject card(JSONObject post, Where where, boolean inCommunity, Icons icons) throws JSONException {
        String fullname = fullname(post);
        String title = text(post, "title");
        long created = post.optLong("created_utc");
        if (fullname == null || title == null || created <= 0) return null;
        boolean nsfw = post.optBoolean("over_18");
        boolean spoiler = post.optBoolean("spoiler");
        boolean obfuscated = nsfw || spoiler;
        JSONArray cells = new JSONArray();
        cells.put(metadataCell(post, fullname, created, where, inCommunity, icons));
        cells.put(new JSONObject()
                .put("__typename", "TitleCell")
                .put("id", cellId("TitleCell", fullname))
                .put("isVisited", false)
                .put("title", title));
        Object flair = flair(post, "link_flair", false);
        if (flair != JSONObject.NULL) {
            JSONObject value = (JSONObject) flair;
            value.put("type", "text");
            value.getJSONObject("template").put("isEditable", false).put("type", "text");
            cells.put(new JSONObject()
                    .put("__typename", "FlairCell")
                    .put("flair", value)
                    .put("id", cellId("FlairCell", fullname)));
        }
        if (nsfw || spoiler) {
            JSONArray indicators = new JSONArray();
            if (nsfw) indicators.put("NSFW");
            if (spoiler) indicators.put("SPOILER");
            cells.put(new JSONObject()
                    .put("__typename", "IndicatorsCell")
                    .put("id", cellId("IndicatorsCell", fullname))
                    .put("indicators", indicators)
                    .put("isShowDevPlatformPrivacyLink", false));
        }
        JSONObject media = mediaCell(post, fullname, obfuscated, where);
        if (media != null) {
            cells.put(media);
        } else {
            String body = previewText(post);
            if (body != null) {
                cells.put(new JSONObject()
                        .put("__typename", "PreviewTextCell")
                        .put("id", cellId("PreviewTextCell", fullname))
                        .put("isRead", false)
                        .put("text", body));
            }
        }
        cells.put(actionCell(post, fullname));
        cells.put(new JSONObject().put("__typename", "MarginCell"));
        JSONArray crosspostCells = new JSONArray();
        for (int i = 0; i < cells.length(); i++) {
            crosspostCells.put(new JSONObject().put("__typename", cells.getJSONObject(i).getString("__typename")));
        }
        return new JSONObject()
                .put("__typename", "CellGroup")
                .put("adPayload", JSONObject.NULL)
                .put("aiDisclosure", JSONObject.NULL)
                .put("cells", cells)
                .put("crosspostCells", crosspostCells)
                .put("groupId", fullname)
                .put("groupRecommendationContext", JSONObject.NULL)
                .put("id", groupId(fullname))
                .put("payload", JSONObject.NULL);
    }

    private static JSONObject metadataCell(JSONObject post, String fullname, long created, Where where,
                                           boolean inCommunity, Icons icons) throws JSONException {
        String author = post.optString("author", "");
        String community = where != null && where.name != null && !where.name.isEmpty() ? where.name
                : post.optString("subreddit", "");
        String color = rgba(where != null ? where.color : null);
        JSONObject cell = new JSONObject()
                .put("__typename", "MetadataCell")
                .put("authorName", deletedName(author) ? "u/[deleted]" : "u/" + author)
                .put("color", color == null ? new JSONObject().put("__typename", "NativeCellColor")
                        : new JSONObject().put("__typename", "CustomCellColor").put("rgbaColor", color))
                .put("createdAt", iso(created))
                .put("iconShape", "ROUND")
                .put("id", cellId("MetadataCell", fullname))
                .put("isBrandAffiliate", false)
                .put("isJoinButtonShown", false)
                .put("isOverflowButtonHidden", false)
                .put("isRecommended", false)
                .put("joinSubredditId", JSONObject.NULL)
                .put("mediaDomain", JSONObject.NULL)
                .put("mediaPath", JSONObject.NULL)
                .put("modUserNoteLabel", JSONObject.NULL)
                .put("statusIndicators", statusIndicators(post))
                .put("trend", JSONObject.NULL)
                .put("viewCount", JSONObject.NULL);
        if (inCommunity) {
            cell.put("detailsLink", deletedName(author) ? JSONObject.NULL : author)
                    .put("detailsString", deletedName(author) ? "[deleted]" : "u/" + author)
                    .put("iconPath", avatar(author, icons));
        } else {
            String icon = where != null ? where.icon : null;
            cell.put("detailsLink", community)
                    .put("detailsString", "r/" + community)
                    .put("iconPath", icon == null ? "" : icon);
        }
        return cell;
    }

    /** Reddit's own pinned and locked markers beside the timestamp. */
    private static JSONArray statusIndicators(JSONObject post) {
        JSONArray indicators = new JSONArray();
        if (post.optBoolean("stickied") || post.optBoolean("pinned")) indicators.put("PINNED");
        if (post.optBoolean("locked")) indicators.put("LOCKED");
        if (removed(post)) indicators.put("REMOVED");
        return indicators;
    }

    private static JSONObject mediaCell(JSONObject post, String fullname, boolean obfuscated, Where where)
            throws JSONException {
        switch (kind(post)) {
            case GALLERY: {
                JSONArray pages = new JSONArray();
                int height = 0;
                for (List<Image> page : gallery(post)) {
                    Image size = feedSize(page);
                    if (size == null) continue;
                    if (pages.length() == 0) height = Math.round(size.height * (1080f / size.width));
                    pages.put(new JSONObject().put("__typename", "GalleryCellPage").put("image",
                            cellMedia(size, obfuscated)));
                }
                if (pages.length() == 0) return null;
                return new JSONObject()
                        .put("__typename", "GalleryCell")
                        .put("height", Math.max(1, Math.min(height, 1920)))
                        .put("id", cellId("GalleryCell", fullname))
                        .put("pages", pages);
            }
            case VIDEO: {
                JSONObject video = redditVideo(post);
                Image size = feedSize(sizes(preview(post)));
                Image stream = new Image(url(video.optString("dash_url")), video.optInt("width"),
                        video.optInt("height"));
                return new JSONObject()
                        .put("__typename", "LegacyVideoCell")
                        .put("callToAction", "")
                        .put("id", cellId("LegacyVideoCell", fullname))
                        .put("isGif", video.optBoolean("is_gif"))
                        .put("media", cellMedia(stream, obfuscated))
                        .put("packagedMedia", JSONObject.NULL)
                        .put("preview", size == null ? JSONObject.NULL : cellMedia(size, obfuscated))
                        .put("subredditId", orNull(where != null ? where.id : null))
                        .put("subredditVisualName", post.optString("subreddit"))
                        .put("title", post.optString("title"))
                        .put("type", "DASH")
                        .put("videoIdentifier", Archive.bare(post.optString("id"), "t3_"));
            }
            case EMBED: {
                JSONObject oembed = embed(post);
                Image size = feedSize(sizes(preview(post)));
                Image player = new Image(url(post.optString("url")), oembed.optInt("width"),
                        oembed.optInt("height"));
                if (size == null || player.url == null) return null;
                if (!"youtube".equalsIgnoreCase(oembed.optString("provider_name"))) {
                    return imageCell(size, fullname, obfuscated);
                }
                return new JSONObject()
                        .put("__typename", "YoutubeCell")
                        .put("createdAt", iso(post.optLong("created_utc")))
                        .put("id", cellId("YoutubeCell", fullname))
                        .put("isAdPost", false)
                        .put("preview", cellMedia(size, obfuscated))
                        .put("title", post.optString("title"))
                        .put("video", cellMedia(player, obfuscated));
            }
            case IMAGE: {
                Image size = feedSize(sizes(preview(post)));
                if (size == null) size = new Image(url(post.optString("url")), 1080, 1080);
                return imageCell(size, fullname, obfuscated);
            }
            case LINK: {
                String link = url(post.optString("url"));
                String thumb = url(post.optString("thumbnail"));
                Image size = feedSize(sizes(preview(post)));
                Object media = thumb != null ? cellMedia(new Image(thumb, post.optInt("thumbnail_width", 140),
                        post.optInt("thumbnail_height", 140)), obfuscated)
                        : size != null ? cellMedia(size, obfuscated) : JSONObject.NULL;
                String domain = text(post, "domain");
                return new JSONObject()
                        .put("__typename", "LinkCell")
                        .put("authorInfo", JSONObject.NULL)
                        .put("domain", domain != null ? domain : host(link))
                        .put("id", cellId("LinkCell", fullname))
                        .put("linkedComment", JSONObject.NULL)
                        .put("media", media)
                        .put("path", link);
            }
            default:
                return null;
        }
    }

    private static JSONObject imageCell(Image size, String fullname, boolean obfuscated) throws JSONException {
        return new JSONObject()
                .put("__typename", "ImageCell")
                .put("id", cellId("ImageCell", fullname))
                .put("media", cellMedia(size, obfuscated));
    }

    private static JSONObject actionCell(JSONObject post, String fullname) throws JSONException {
        return new JSONObject()
                .put("__typename", "ActionCell")
                .put("commentCount", Math.max(0, post.optInt("num_comments")))
                .put("crosspostCount", JSONObject.NULL)
                .put("goldenUpvoteInfo", JSONObject.NULL)
                .put("id", cellId("ActionCell", fullname))
                .put("isCrosspostable", false)
                .put("isModeratable", false)
                .put("isScoreHidden", false)
                .put("isShareButtonHidden", false)
                .put("isTranslatable", false)
                .put("isTranslated", false)
                .put("score", post.optInt("score", 1))
                .put("shareCount", JSONObject.NULL)
                .put("viewCount", JSONObject.NULL)
                .put("voteState", "NONE");
    }

    /** Body text as Reddit's previews show it: markdown removed, one line, at most 300 characters. */
    static String previewText(JSONObject record) {
        String body = text(record, "selftext");
        if (body == null) body = text(record, "body");
        if (body == null || !ThreadRecovery.usable(body)) return null;
        String plain = plain(body).replaceAll("\\s+", " ").trim();
        if (plain.isEmpty()) return null;
        return plain.length() > 300 ? plain.substring(0, 300) : plain;
    }

    /** Markdown as plain text, one line per block, as Reddit sends a post's {@code html}. */
    static String plain(String markdown) {
        return markdown
                .replaceAll("!?\\[([^\\]]*)]\\([^)]*\\)", "$1")
                .replaceAll("(?m)^\\s{0,3}([-*_]\\s*){3,}$", "")
                .replaceAll("(?m)^\\s{0,3}(&gt;|>)+\\s*", "")
                .replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "")
                .replaceAll("(?m)^\\s{0,3}([-*+]|\\d+\\.)\\s+", "")
                .replaceAll("(?m)^\\s*\\|?\\s*:?-{3,}.*$", "")
                .replace("|", " ")
                .replaceAll("[*_~`]{1,3}", "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&#x200B;", "")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("(?m)^ +| +$", "")
                .replaceAll("\\n{2,}", "\n")
                .trim();
    }

    private static String host(String link) {
        if (link == null) return "";
        int start = link.indexOf("://");
        String rest = start < 0 ? link : link.substring(start + 3);
        int end = rest.indexOf('/');
        String host = end < 0 ? rest : rest.substring(0, end);
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    // ---- Post page --------------------------------------------------------------------------------------------------

    /** Markdown, Reddit's richtext document and plain preview of a body, as Reddit's {@code Content}. */
    static JSONObject content(String markdown, boolean comment) throws JSONException {
        JSONObject content = new JSONObject();
        if (comment) content.put("__typename", "Content");
        String preview = previewText(new JSONObject().put("selftext", markdown));
        String plain = plain(markdown);
        content.put("html", plain.isEmpty() ? JSONObject.NULL : plain)
                .put("markdown", markdown)
                .put("preview", orNull(preview))
                .put("richtext", RichText.document(markdown))
                .put("richtextMedia", new JSONArray());
        if (comment) {
            content.remove("html");
            content.put("translationInfo", new JSONObject().put("isTranslated", false)
                    .put("translatedLanguage", JSONObject.NULL)).put("typeHint", "RTJSON");
        }
        return content;
    }

    /**
     * A post as {@code PostsByIds} sends it, for Reddit's post page and its feed prefetch. Archived and read-only, as
     * Reddit marks its own posts older than six months.
     */
    static JSONObject post(JSONObject post, Where where, Icons icons) throws JSONException {
        String fullname = fullname(post);
        String title = text(post, "title");
        long created = post.optLong("created_utc");
        if (fullname == null || title == null || created <= 0) return null;
        Kind kind = kind(post);
        boolean self = kind == Kind.TEXT;
        String body = text(post, "selftext");
        boolean usableBody = body != null && ThreadRecovery.usable(body);
        String link = self ? "https://www.reddit.com" + permalink(post) : url(post.optString("url"));
        String domain = text(post, "domain");
        Object edited = post.opt("edited");
        long editedAt = edited instanceof Number ? ((Number) edited).longValue() : 0;
        JSONObject result = new JSONObject()
                .put("__typename", "SubredditPost")
                .put("aiDisclosure", JSONObject.NULL)
                .put("authorCommunityBadge", JSONObject.NULL)
                .put("authorFlair", flair(post, "author_flair", true))
                .put("authorInfo", redditor(post.optString("author"), text(post, "author_fullname"), icons))
                .put("automatedFeedback", JSONObject.NULL)
                .put("awardings", new JSONArray())
                .put("commentCount", Math.max(0, post.optInt("num_comments")))
                .put("content", usableBody ? content(body, false) : JSONObject.NULL)
                .put("createdAt", iso(created))
                .put("crosspostCount", JSONObject.NULL)
                .put("crosspostRoot", JSONObject.NULL)
                .put("crowdControlLevel", "OFF")
                .put("devvit", JSONObject.NULL)
                .put("distinguishedAs", "moderator".equals(post.optString("distinguished")) ? "MODERATOR"
                        : JSONObject.NULL)
                .put("domain", domain != null ? domain : "self." + post.optString("subreddit"))
                .put("editedAt", editedAt > 0 ? iso(editedAt) : JSONObject.NULL)
                .put("flair", flair(post, "link_flair", false))
                .put("followedForNotificationsStatus", "NOT_FOLLOWING")
                .put("gallery", kind == Kind.GALLERY ? fullGallery(post) : JSONObject.NULL)
                .put("id", fullname)
                .put("isArchived", true)
                .put("isAuthorBlocked", false)
                .put("isCommercialCommunication", false)
                .put("isContestMode", false)
                .put("isCrosspostable", false)
                .put("isCrowdControlFilterEnabled", false)
                .put("isFollowed", false)
                .put("isGildable", false)
                .put("isHidden", false)
                .put("isLocked", post.optBoolean("locked"))
                .put("isNsfw", post.optBoolean("over_18"))
                .put("isPollIncluded", false)
                .put("isSaved", false)
                .put("isScoreHidden", false)
                .put("isSelfPost", self)
                .put("isSpoiler", post.optBoolean("spoiler"))
                .put("isStickied", post.optBoolean("stickied"))
                .put("isTranslatable", false)
                .put("isTranslated", false)
                .put("languageCode", JSONObject.NULL)
                .put("media", fullMedia(post, kind))
                .put("mediaSynthesis", JSONObject.NULL)
                .put("moderationInfo", JSONObject.NULL)
                .put("outboundLink", link == null ? JSONObject.NULL
                        : new JSONObject().put("expiresAt", JSONObject.NULL).put("url", link))
                .put("permalink", permalink(post))
                .put("poll", JSONObject.NULL)
                .put("postEventInfo", JSONObject.NULL)
                .put("postStats", new JSONObject().put("shareAllTotal", 0).put("viewCountTotal", JSONObject.NULL)
                        .put("viewCountUnique7Day", JSONObject.NULL))
                .put("postStatsPrivate", new JSONObject().put("viewCountTotals", JSONObject.NULL))
                .put("postTitle", title)
                .put("removedByCategory", JSONObject.NULL)
                .put("score", post.optInt("score", 1))
                .put("subreddit", subreddit(post, where))
                .put("suggestedCommentSort", JSONObject.NULL)
                .put("thumbnail", thumbnail(post))
                .put("translatedLanguage", JSONObject.NULL)
                .put("trend", JSONObject.NULL)
                .put("upvoteRatio", post.optDouble("upvote_ratio", 1.0))
                .put("url", link != null ? link : "https://www.reddit.com" + permalink(post))
                .put("voteState", "NONE");
        return result;
    }

    private static Object thumbnail(JSONObject post) throws JSONException {
        String thumb = url(post.optString("thumbnail"));
        if (thumb == null) return JSONObject.NULL;
        return mediaSource(new Image(thumb, post.optInt("thumbnail_width", 140), post.optInt("thumbnail_height", 140)));
    }

    private static Object fullMedia(JSONObject post, Kind kind) throws JSONException {
        if (kind == Kind.TEXT || kind == Kind.GALLERY) return JSONObject.NULL;
        List<Image> sizes = sizes(preview(post));
        if (sizes.isEmpty() && kind == Kind.IMAGE) sizes = Collections.singletonList(
                new Image(url(post.optString("url")), 1080, 1080));
        if (sizes.isEmpty() && kind == Kind.LINK) return JSONObject.NULL;
        JSONObject media = new JSONObject()
                .put("__typename", "Media")
                .put("animated", JSONObject.NULL)
                .put("download", JSONObject.NULL)
                .put("obfuscated_still", still(Collections.emptyList(), false))
                .put("packagedMedia", JSONObject.NULL)
                .put("still", still(sizes, true))
                .put("streaming", JSONObject.NULL)
                .put("typeHint", kind == Kind.VIDEO ? "VIDEO" : kind == Kind.EMBED ? "EMBED"
                        : kind == Kind.LINK ? "LINK" : "IMAGE")
                .put("video", JSONObject.NULL);
        if (kind == Kind.VIDEO) {
            JSONObject video = redditVideo(post);
            media.put("streaming", new JSONObject()
                    .put("__typename", "StreamingMedia")
                    .put("dashUrl", url(video.optString("dash_url")))
                    .put("dimensions", new JSONObject().put("height", video.optInt("height"))
                            .put("width", video.optInt("width")))
                    .put("duration", video.optInt("duration"))
                    .put("hlsUrl", orNull(url(video.optString("hls_url"))))
                    .put("isGif", video.optBoolean("is_gif"))
                    .put("scrubberMediaUrl", orNull(url(video.optString("scrubber_media_url")))));
        } else if (kind == Kind.EMBED) {
            JSONObject oembed = embed(post);
            media.put("video", new JSONObject()
                    .put("__typename", "VideoMedia")
                    .put("attribution", new JSONObject()
                            .put("authorName", orNull(text(oembed, "author_name")))
                            .put("authorUrl", orNull(url(oembed.optString("author_url"))))
                            .put("description", JSONObject.NULL)
                            .put("providerName", orNull(text(oembed, "provider_name")))
                            .put("providerUrl", orNull(url(oembed.optString("provider_url"))))
                            .put("title", orNull(text(oembed, "title"))))
                    .put("dimensions", new JSONObject().put("height", oembed.optInt("height"))
                            .put("width", oembed.optInt("width")))
                    .put("embedHtml", orNull(text(oembed, "html")))
                    .put("url", url(post.optString("url"))));
        }
        return media;
    }

    private static JSONObject fullGallery(JSONObject post) throws JSONException {
        JSONArray items = new JSONArray();
        JSONObject data = post.optJSONObject("gallery_data");
        JSONArray refs = data == null ? null : data.optJSONArray("items");
        List<List<Image>> pages = gallery(post);
        for (int i = 0; pages != null && i < pages.size(); i++) {
            List<Image> sizes = pages.get(i);
            Image source = sizes.get(sizes.size() - 1);
            JSONObject ref = refs == null ? null : refs.optJSONObject(i);
            JSONObject asset = new JSONObject()
                    .put("__typename", "ImageAsset")
                    .put("height", source.height)
                    .put("id", ref == null ? String.valueOf(i) : ref.optString("media_id", String.valueOf(i)))
                    .put("mimetype", "image/jpeg")
                    .put("status", "VALID")
                    .put("url", source.url)
                    .put("userId", JSONObject.NULL)
                    .put("width", source.width);
            for (String[] named : STILL_SIZES) {
                Image match = null;
                for (Image size : sizes) if (size.width == Integer.parseInt(named[1])) match = size;
                asset.put(named[0], match == null ? JSONObject.NULL : mediaSource(match));
                asset.put("obfuscated_" + named[0], JSONObject.NULL);
            }
            items.put(new JSONObject()
                    .put("__typename", "PostGalleryItem")
                    .put("adEvents", JSONObject.NULL)
                    .put("adUrl", JSONObject.NULL)
                    .put("callToAction", JSONObject.NULL)
                    .put("caption", ref == null ? JSONObject.NULL : orNull(text(ref, "caption")))
                    .put("displayAddress", JSONObject.NULL)
                    .put("id", ref == null ? String.valueOf(i) : String.valueOf(ref.optLong("id", i)))
                    .put("media", asset)
                    .put("outboundUrl", ref == null ? JSONObject.NULL : orNull(url(ref.optString("outbound_url"))))
                    .put("overlayData", JSONObject.NULL)
                    .put("subcaptionStrikethrough", JSONObject.NULL));
        }
        return new JSONObject().put("items", items);
    }

    private static JSONObject subreddit(JSONObject post, Where where) throws JSONException {
        String name = where != null && where.name != null && !where.name.isEmpty() ? where.name
                : post.optString("subreddit");
        String id = where != null && where.id != null ? where.id : post.optString("subreddit_id", "t5_0");
        String icon = where != null ? where.icon : null;
        String color = where != null ? ActivityCards.validHex(where.color) : null;
        return new JSONObject()
                .put("__typename", "Subreddit")
                .put("communityPermissions", new JSONObject().put("isModRemovedContentReadAllowed", false))
                .put("communityStatus", JSONObject.NULL)
                .put("id", id)
                .put("isNsfw", where != null && where.nsfw)
                .put("isQuarantined", false)
                .put("isSubscribed", false)
                .put("isThumbnailsEnabled", false)
                .put("isTitleSafe", true)
                .put("isUserBanned", false)
                .put("modPermissions", JSONObject.NULL)
                .put("name", name)
                .put("prefixedName", "r/" + name)
                .put("styles", new JSONObject()
                        .put("backgroundColor", JSONObject.NULL)
                        .put("bannerBackgroundImage", JSONObject.NULL)
                        .put("icon", orNull(icon))
                        .put("legacyIcon", JSONObject.NULL)
                        .put("legacyPrimaryColor", JSONObject.NULL)
                        .put("primaryColor", orNull(color)))
                .put("subscribersCount", post.optDouble("subreddit_subscribers", 0))
                .put("tippingStatus", JSONObject.NULL)
                .put("title", name)
                .put("type", "ARCHIVED")
                .put("whitelistStatus", JSONObject.NULL);
    }

    /** {@code AdaptivePDP}'s small post header: Reddit draws the page from {@code PostsByIds} and comments. */
    static JSONObject pagePost(JSONObject post, Where where) throws JSONException {
        String fullname = fullname(post);
        if (fullname == null) return null;
        String name = where != null && where.name != null && !where.name.isEmpty() ? where.name
                : post.optString("subreddit");
        String id = where != null && where.id != null ? where.id : post.optString("subreddit_id", "t5_0");
        return new JSONObject()
                .put("__typename", "SubredditPost")
                .put("detailComponents", new JSONObject()
                        .put("__typename", "DetailComponents")
                        .put("components", new JSONObject().put("edges", new JSONArray().put(new JSONObject()
                                .put("node", new JSONObject()
                                        .put("__typename", "CommentForestPlaceholderFeedElement")
                                        .put("id", fullname + "_comment_forest"))))))
                .put("id", fullname)
                .put("subreddit", new JSONObject().put("id", id).put("name", name))
                .put("title", post.optString("title"));
    }

    // ---- Comments ---------------------------------------------------------------------------------------------------

    /** One comment as {@code PostComments} sends it. */
    static JSONObject comment(JSONObject record, JSONObject post, Icons icons) throws JSONException {
        String id = Archive.bare(record.optString("id", null), "t1_");
        String body = text(record, "body");
        long created = record.optLong("created_utc");
        if (id == null || body == null || created <= 0) return null;
        String author = record.optString("author", "");
        boolean deleted = deletedName(author);
        String postAuthor = post == null ? null : post.optString("author", null);
        Object edited = record.opt("edited");
        long editedAt = edited instanceof Number ? ((Number) edited).longValue() : 0;
        String base = post != null ? permalink(post) : "/comments/" + Archive.bare(record.optString("link_id"), "t3_")
                + "/";
        if (!base.endsWith("/")) base += "/";
        return new JSONObject()
                .put("__typename", "Comment")
                .put("aiDisclosure", JSONObject.NULL)
                .put("authorCommunityBadge", JSONObject.NULL)
                .put("authorFlair", flair(record, "author_flair", true))
                .put("authorInfo", redditor(author, text(record, "author_fullname"), icons))
                .put("commentStats", JSONObject.NULL)
                .put("content", content(body, true))
                .put("createdAt", iso(created))
                .put("distinguishedAs", "moderator".equals(record.optString("distinguished")) ? "MODERATOR"
                        : JSONObject.NULL)
                .put("editedAt", editedAt > 0 ? iso(editedAt) : JSONObject.NULL)
                .put("id", "t1_" + id)
                .put("initiallyCollapsedReason", JSONObject.NULL)
                .put("isAdminTakedown", false)
                .put("isArchived", true)
                .put("isCommercialCommunication", false)
                .put("isGildable", false)
                .put("isInitiallyCollapsed", false)
                .put("isLocked", false)
                .put("isOP", !deleted && author.equalsIgnoreCase(postAuthor))
                .put("isRemoved", false)
                .put("isSaved", false)
                .put("isScoreHidden", false)
                .put("isStickied", record.optBoolean("stickied"))
                .put("isTranslatable", false)
                .put("languageCode", JSONObject.NULL)
                .put("permalink", base + id + "/")
                .put("removedByCategory", JSONObject.NULL)
                .put("score", record.optInt("score", 1))
                .put("tombstone", JSONObject.NULL)
                .put("voteState", "NONE");
    }

    /**
     * Reddit's {@code commentForest} for a thread: the archive's comments threaded by parent, best first at each
     * level like Reddit's default sort, depth-first as Reddit lists them, at most {@code maxDepth} deep.
     */
    static JSONObject forest(JSONObject post, List<JSONObject> records, int maxDepth, Icons icons)
            throws JSONException {
        String postFullname = fullname(post);
        Map<String, List<JSONObject>> children = new HashMap<>();
        Map<String, JSONObject> byId = new HashMap<>();
        for (JSONObject record : records) {
            String id = Archive.bare(record.optString("id", null), "t1_");
            if (id == null || byId.containsKey("t1_" + id)) continue;
            byId.put("t1_" + id, record);
        }
        for (JSONObject record : byId.values()) {
            String parent = record.optString("parent_id", "");
            if (!parent.startsWith("t1_") || !byId.containsKey(parent)) parent = postFullname;
            children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(record);
        }
        for (List<JSONObject> list : children.values()) {
            list.sort((a, b) -> {
                int byScore = Integer.compare(b.optInt("score"), a.optInt("score"));
                return byScore != 0 ? byScore : Long.compare(a.optLong("created_utc"), b.optLong("created_utc"));
            });
        }
        JSONArray trees = new JSONArray();
        addTrees(trees, children, postFullname, null, 0, maxDepth, post, icons);
        return new JSONObject()
                .put("__typename", "CommentForest")
                .put("adEligibility", new JSONObject().put("adEligibility", "INELIGIBLE")
                        .put("expiresAt", JSONObject.NULL))
                .put("appliedSort", "CONFIDENCE")
                .put("pageInfo", new JSONObject().put("commentCount", trees.length())
                        .put("consistencyToken", JSONObject.NULL).put("hasNextPage", false))
                .put("trees", trees);
    }

    private static void addTrees(JSONArray trees, Map<String, List<JSONObject>> children, String parentKey,
                                 String parentId, int depth, int maxDepth, JSONObject post, Icons icons)
            throws JSONException {
        List<JSONObject> list = children.get(parentKey);
        if (list == null || depth > maxDepth) return;
        for (JSONObject record : list) {
            JSONObject node = comment(record, post, icons);
            if (node == null) continue;
            String id = node.getString("id");
            List<JSONObject> below = children.get(id);
            trees.put(new JSONObject()
                    .put("childCount", below == null ? 0 : below.size())
                    .put("depth", depth)
                    .put("more", JSONObject.NULL)
                    .put("node", node)
                    .put("parentId", orNull(parentId)));
            addTrees(trees, children, id, id, depth + 1, maxDepth, post, icons);
        }
    }

    /** {@code PostComments}' post wrapper around a forest. */
    static JSONObject commentsPage(JSONObject post, Where where, JSONObject forest) throws JSONException {
        String name = where != null && where.name != null && !where.name.isEmpty() ? where.name
                : post.optString("subreddit");
        String id = where != null && where.id != null ? where.id : post.optString("subreddit_id", "t5_0");
        return new JSONObject()
                .put("__typename", "SubredditPost")
                .put("commentCount", Math.max(post.optInt("num_comments"), forest.getJSONArray("trees").length()))
                .put("commentForest", forest)
                .put("id", fullname(post))
                .put("isLocked", true)
                .put("isNsfw", post.optBoolean("over_18"))
                .put("subreddit", new JSONObject()
                        .put("id", id)
                        .put("isQuarantined", false)
                        .put("moderation", new JSONObject().put("isShowCommentRemovalReasonPrompt", false))
                        .put("name", name)
                        .put("prefixedName", "r/" + name)
                        .put("tippingStatus", JSONObject.NULL))
                .put("title", post.optString("title"));
    }
}
