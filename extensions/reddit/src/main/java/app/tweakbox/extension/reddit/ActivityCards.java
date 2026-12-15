package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.util.Locale;

/**
 * Builds full native Reddit SDUI {@code CellGroup} post cards ({@code MetadataCell}, {@code TitleCell},
 * {@code FlairCell}, {@code IndicatorsCell}, {@code GalleryCell}/{@code ImageCell}/{@code LinkCell},
 * {@code PreviewTextCell}, and {@code ActionCell}/{@code MetricCell}) so recovered posts look and behave like native
 * feed cards without verbose source prefixes in the text.
 */
final class ActivityCards {
    private ActivityCards() {}

    static JSONObject post(JSONObject row, boolean communityFeed, String fallbackSubIcon, ActivityBadges.Kind badge)
            throws JSONException {
        String id = Archive.bare(row.optString("id", null), "t3_");
        String title = row.optString("title", "").trim();
        if (id == null || row.isNull("title") || !ThreadRecovery.usable(title)) return null;
        long created = row.optLong("created_utc", 0);
        if (created <= 0) return null;
        String key = "t3_" + id;
        String subreddit = row.optString("subreddit", "").trim();
        String author = row.optString("author", "").trim();
        boolean removed = !row.isNull("removed_by_category") || row.optBoolean("is_removed");
        ActivityBadges.Kind effectiveBadge = removed ? ActivityBadges.Kind.REMOVED : badge;

        JSONArray cells = new JSONArray();
        cells.put(metadataCell(key, row, created, subreddit, author, communityFeed, fallbackSubIcon, effectiveBadge));
        cells.put(new JSONObject()
                .put("__typename", "TitleCell")
                .put("id", key + "_title")
                .put("title", title)
                .put("isVisited", false));

        JSONObject flair = flairCell(key, row);
        if (flair != null) cells.put(flair);

        JSONObject indicators = indicatorsCell(key, row);
        if (indicators != null) cells.put(indicators);

        boolean hasMedia = appendMediaCell(cells, key, row);
        String body = cleanBody(row);
        if (body != null && (!hasMedia || body.length() <= 400)) {
            cells.put(new JSONObject()
                    .put("__typename", "PreviewTextCell")
                    .put("id", key + "_preview")
                    .put("text", body)
                    .put("isRead", false));
        }

        // Archived communities are read-only (MetricCell); live hidden profile posts keep the full native ActionCell.
        cells.put(communityFeed ? metricCell(key, row) : actionCell(key, row));

        return new JSONObject()
                .put("__typename", "CellGroup")
                .put("id", key)
                .put("groupId", key)
                .put("cells", cells)
                .put("crosspostCells", new JSONArray())
                .put("behaviors", new JSONArray());
    }

    private static JSONObject metadataCell(String key, JSONObject row, long created, String subreddit, String author,
                                           boolean communityFeed, String fallbackSubIcon, ActivityBadges.Kind badge)
            throws JSONException {
        String icon = sanitizeRedditUrl(row.optString("subreddit_icon", ""));
        if (icon.isEmpty() && fallbackSubIcon != null) icon = sanitizeRedditUrl(fallbackSubIcon);
        String colorHex = validHex(row.optString("subreddit_color", ""));
        JSONObject color = colorHex != null
                ? new JSONObject().put("__typename", "CustomCellColor").put("rgbaColor", colorHex)
                : new JSONObject().put("__typename", "NativeCellColor");
        String detailsString = communityFeed
                ? (author.isEmpty() ? "[deleted]" : "u/" + author)
                : (subreddit.isEmpty() ? "" : "r/" + subreddit);
        String detailsLink = communityFeed
                ? (author.isEmpty() ? null : "/u/" + author)
                : (subreddit.isEmpty() ? null : "/r/" + subreddit);
        JSONArray statusIndicators = new JSONArray();
        JSONObject cell = new JSONObject()
                .put("__typename", "MetadataCell")
                .put("id", key + "_meta")
                .put("createdAt", Instant.ofEpochSecond(created).toString())
                .put("color", color)
                .put("iconPath", icon)
                .put("iconShape", "ROUND")
                .put("isJoinButtonShown", false)
                .put("isOverflowButtonHidden", communityFeed)
                .put("isRecommended", false)
                .put("statusIndicators", statusIndicators)
                .put("isBrandAffiliate", false);
        if (!detailsString.isEmpty()) cell.put("detailsString", detailsString);
        if (detailsLink != null) cell.put("detailsLink", detailsLink);
        if (!author.isEmpty()) cell.put("authorName", "u/" + author);
        return cell;
    }

    private static JSONObject flairCell(String key, JSONObject row) throws JSONException {
        String text = row.optString("flair_text", row.optString("link_flair_text", "")).trim();
        if (text.isEmpty() || "null".equals(text)) return null;
        String textColor = "light".equalsIgnoreCase(row.optString("flair_color",
                row.optString("link_flair_text_color", ""))) ? "LIGHT" : "DARK";
        String bg = validHex(row.optString("flair_bg", row.optString("link_flair_background_color", "")));
        JSONObject template = new JSONObject()
                .put("isEditable", false)
                .put("textColor", textColor)
                .put("type", "text")
                .put("backgroundColor", bg != null ? bg : JSONObject.NULL);
        JSONObject flair = new JSONObject()
                .put("type", "text")
                .put("text", text)
                .put("richtext", JSONObject.NULL)
                .put("textColor", textColor)
                .put("template", template);
        return new JSONObject()
                .put("__typename", "FlairCell")
                .put("id", key + "_flair")
                .put("flair", flair);
    }

    private static JSONObject indicatorsCell(String key, JSONObject row) throws JSONException {
        boolean nsfw = row.optBoolean("over_18") || row.optBoolean("over18");
        boolean spoiler = row.optBoolean("spoiler");
        if (!nsfw && !spoiler) return null;
        JSONArray list = new JSONArray();
        if (nsfw) list.put("NSFW");
        if (spoiler) list.put("SPOILER");
        return new JSONObject()
                .put("__typename", "IndicatorsCell")
                .put("id", key + "_ind")
                .put("isShowDevPlatformPrivacyLink", false)
                .put("indicators", list);
    }

    private static boolean appendMediaCell(JSONArray cells, String key, JSONObject row) throws JSONException {
        boolean obfuscated = row.optBoolean("spoiler");
        // 1. Gallery (from SearchPosts normalized gallery[] or Arctic Shift gallery_data + media_metadata)
        JSONArray pages = extractGalleryPages(row, obfuscated);
        if (pages != null && pages.length() > 1) {
            int firstH = pages.getJSONObject(0).getJSONObject("image").getJSONObject("size").optInt("height", 600);
            int firstW = pages.getJSONObject(0).getJSONObject("image").getJSONObject("size").optInt("width", 800);
            int height = Math.max(240, Math.min(1200, firstW > 0 ? (firstH * 800) / firstW : firstH));
            cells.put(new JSONObject()
                    .put("__typename", "GalleryCell")
                    .put("id", key + "_gallery")
                    .put("height", height)
                    .put("pages", pages));
            return true;
        }
        // 2. Single Image (from SearchPosts preview_url, Arctic Shift preview.images[0].source, or direct image URL)
        JSONObject imageSource = extractImageSource(row, obfuscated);
        if (imageSource != null) {
            cells.put(new JSONObject()
                    .put("__typename", "ImageCell")
                    .put("id", key + "_image")
                    .put("media", imageSource));
            return true;
        }
        // 3. External Link (non-self post with an outbound http/https URL)
        String url = unescapeUrl(row.optString("url", ""));
        String domain = row.optString("domain", "").trim();
        boolean isSelf = row.optBoolean("is_self") || domain.startsWith("self.");
        if (!isSelf && isHttpsOrHttp(url) && !url.contains("/comments/")) {
            if (domain.isEmpty()) domain = hostOf(url);
            if (!domain.isEmpty()) {
                JSONObject link = new JSONObject()
                        .put("__typename", "LinkCell")
                        .put("id", key + "_link")
                        .put("path", url)
                        .put("domain", domain);
                JSONObject thumb = extractThumbnailSource(row, obfuscated);
                if (thumb != null) link.put("media", thumb);
                cells.put(link);
                return true;
            }
        }
        return false;
    }

    private static JSONArray extractGalleryPages(JSONObject row, boolean obfuscated) throws JSONException {
        JSONArray pages = new JSONArray();
        JSONArray normalized = row.optJSONArray("gallery");
        if (normalized != null && normalized.length() > 0) {
            for (int i = 0; i < normalized.length() && pages.length() < 10; i++) {
                JSONObject item = normalized.optJSONObject(i);
                if (item == null) continue;
                String url = unescapeUrl(item.optString("url", ""));
                if (!isHttpsOrHttp(url)) continue;
                int w = Math.max(1, item.optInt("w", 800));
                int h = Math.max(1, item.optInt("h", 600));
                pages.put(galleryPage(url, w, h, obfuscated));
            }
            return pages.length() > 0 ? pages : null;
        }
        JSONObject galleryData = row.optJSONObject("gallery_data");
        JSONObject meta = row.optJSONObject("media_metadata");
        if (galleryData == null || meta == null) return null;
        JSONArray items = galleryData.optJSONArray("items");
        if (items == null) return null;
        for (int i = 0; i < items.length() && pages.length() < 10; i++) {
            JSONObject ref = items.optJSONObject(i);
            String mediaId = ref == null ? null : ref.optString("media_id", "");
            JSONObject entry = mediaId == null || mediaId.isEmpty() ? null : meta.optJSONObject(mediaId);
            JSONObject src = entry == null ? null : entry.optJSONObject("s");
            if (src == null) continue;
            String url = unescapeUrl(src.optString("u", src.optString("gif", "")));
            if (!isHttpsOrHttp(url)) continue;
            int w = Math.max(1, src.optInt("x", 800));
            int h = Math.max(1, src.optInt("y", 600));
            pages.put(galleryPage(url, w, h, obfuscated));
        }
        return pages.length() > 0 ? pages : null;
    }

    private static JSONObject galleryPage(String url, int w, int h, boolean obfuscated) throws JSONException {
        return new JSONObject()
                .put("__typename", "GalleryCellPage")
                .put("image", mediaSource(url, w, h, obfuscated));
    }

    private static JSONObject extractImageSource(JSONObject row, boolean obfuscated) throws JSONException {
        String previewUrl = unescapeUrl(row.optString("preview_url", ""));
        if (isHttpsOrHttp(previewUrl)) {
            return mediaSource(previewUrl, Math.max(1, row.optInt("preview_w", 800)),
                    Math.max(1, row.optInt("preview_h", 600)), obfuscated);
        }
        JSONObject preview = row.optJSONObject("preview");
        if (preview != null) {
            JSONArray images = preview.optJSONArray("images");
            JSONObject first = images != null && images.length() > 0 ? images.optJSONObject(0) : null;
            JSONObject src = first == null ? null : first.optJSONObject("source");
            if (src != null) {
                String url = unescapeUrl(src.optString("url", ""));
                if (isHttpsOrHttp(url)) {
                    return mediaSource(url, Math.max(1, src.optInt("width", 800)),
                            Math.max(1, src.optInt("height", 600)), obfuscated);
                }
            }
        }
        String direct = unescapeUrl(row.optString("url", ""));
        if (isDirectImageUrl(direct)) {
            return mediaSource(direct, 1080, 1080, obfuscated);
        }
        return null;
    }

    private static JSONObject extractThumbnailSource(JSONObject row, boolean obfuscated) throws JSONException {
        String thumb = unescapeUrl(row.optString("thumbnail", ""));
        if (!isHttpsOrHttp(thumb)) return null;
        return mediaSource(thumb, Math.max(1, row.optInt("thumbnail_width", 140)),
                Math.max(1, row.optInt("thumbnail_height", 140)), obfuscated);
    }

    private static JSONObject mediaSource(String url, int w, int h, boolean obfuscated) throws JSONException {
        return new JSONObject()
                .put("__typename", "CellMediaSource")
                .put("path", url)
                .put("isObfuscated", obfuscated)
                .put("size", new JSONObject().put("width", w).put("height", h));
    }

    private static JSONObject actionCell(String key, JSONObject row) throws JSONException {
        return new JSONObject()
                .put("__typename", "ActionCell")
                .put("id", key + "_action")
                .put("isScoreHidden", false)
                .put("isModeratable", false)
                .put("commentCount", Math.max(0, row.optInt("num_comments", 0)))
                .put("score", row.optInt("score", 1))
                .put("voteState", "NONE")
                .put("isCrosspostable", false)
                .put("isTranslatable", false)
                .put("isTranslated", false)
                .put("isShareButtonHidden", false);
    }

    private static JSONObject metricCell(String key, JSONObject row) throws JSONException {
        return new JSONObject()
                .put("__typename", "MetricCell")
                .put("id", key + "_metric")
                .put("commentCount", Math.max(0, row.optInt("num_comments", 0)))
                .put("score", row.optInt("score", 1))
                .put("isScoreHidden", false);
    }

    private static String cleanBody(JSONObject row) {
        String preview = row.isNull("preview_text") ? "" : row.optString("preview_text", "").trim();
        if (ThreadRecovery.usable(preview)) return preview;
        String selftext = row.isNull("selftext") ? "" : row.optString("selftext", "").trim();
        return ThreadRecovery.usable(selftext) ? selftext : null;
    }

    static String sanitizeRedditUrl(String raw) {
        String url = unescapeUrl(raw);
        if (!url.startsWith("https://")) return "";
        String host = hostOf(url).toLowerCase(Locale.ROOT);
        if (host.equals("redd.it") || host.endsWith(".redd.it")
                || host.equals("redditmedia.com") || host.endsWith(".redditmedia.com")
                || host.equals("reddituploads.com") || host.endsWith(".reddituploads.com")
                || host.equals("reddit.com") || host.endsWith(".reddit.com")
                || host.equals("redditstatic.com") || host.endsWith(".redditstatic.com")) {
            return url;
        }
        return "";
    }

    static String validHex(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        return value.matches("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?") ? value : null;
    }

    static String unescapeUrl(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.isEmpty() || "null".equals(value)) return "";
        return value.replace("&amp;", "&");
    }

    private static boolean isHttpsOrHttp(String url) {
        return url.startsWith("https://") || url.startsWith("http://");
    }

    private static boolean isDirectImageUrl(String url) {
        if (!isHttpsOrHttp(url)) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        if (q >= 0) lower = lower.substring(0, q);
        return lower.contains("://i.redd.it/") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif");
    }

    private static String hostOf(String url) {
        int start = url.indexOf("://");
        if (start < 0) return "";
        start += 3;
        int end = url.indexOf('/', start);
        String host = end < 0 ? url.substring(start) : url.substring(start, end);
        int at = host.lastIndexOf('@');
        if (at >= 0) host = host.substring(at + 1);
        int colon = host.indexOf(':');
        return colon >= 0 ? host.substring(0, colon) : host;
    }
}
