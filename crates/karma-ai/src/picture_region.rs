use zeroize::Zeroizing;

use crate::{FrameRegion, PreparedFrame};

/// Edge of a square cell, in prepared-frame pixels.
const CELL_EDGE: usize = 8;
const CELL_PIXELS: usize = CELL_EDGE * CELL_EDGE;
/// Flat tones looked for in one frame: pages, their canvas, toolbars, side bars and the like.
const MAXIMUM_FLAT_TONES: usize = 8;
/// Share of the frame that a flat tone covers at least.
const MINIMUM_FLAT_TONE_PERCENT: u64 = 4;
/// A flat tone is a spike: this share of the pixels within `FLAT_TONE_SURROUND` levels lies within
/// `FLAT_TONE_SPIKE` levels. The smooth shades of a photo spread over all of them.
const MINIMUM_FLAT_TONE_SHARPNESS_PERCENT: u64 = 70;
const FLAT_TONE_SPIKE: usize = 1;
const FLAT_TONE_SURROUND: usize = 6;
/// Pixels this close to a flat tone belong to it.
const FLAT_TONE_REACH: usize = 10;
/// A cell with more flat pixels than this holds text or background rather than a picture.
const MAXIMUM_FLAT_CELL_PERCENT: usize = 25;
/// Smaller pictures are mostly avatars, emoji and icons.
const MINIMUM_PICTURE_EDGE: usize = 48;
/// Picture cells must fill this share of their bounds, which rejects sparse text.
const MINIMUM_PICTURE_FILL_PERCENT: usize = 60;
/// Longer, thinner groups are toolbars and text lines rather than pictures.
const MAXIMUM_PICTURE_ASPECT_RATIO: usize = 4;
/// A panel in one shade is no picture: no `TONE_BAND` neighboring levels may hold more than this.
const MAXIMUM_PICTURE_TONE_PERCENT: u64 = 60;
const TONE_BAND: usize = 9;
/// Bounds the extra inferences that one frame can cost.
const MAXIMUM_PICTURE_REGIONS: usize = 2;

const LEVELS: usize = 256;

/// Finds the parts of `frame` with continuous tones, such as photos, video and shaded drawings,
/// largest first. Text, documents, code and other flat-colored interface have none, whatever
/// their colors are: their pixels gather around the few tones of their backgrounds.
pub(crate) fn picture_regions(frame: &PreparedFrame) -> Vec<FrameRegion> {
    let width = frame.dimensions().width() as usize;
    let (columns, rows) = (
        width / CELL_EDGE,
        frame.dimensions().height() as usize / CELL_EDGE,
    );
    let mut lumas = Zeroizing::new(Vec::with_capacity(frame.pixels().len() / 4));
    lumas.extend(frame.pixels().chunks_exact(4).map(|pixel| {
        ((77 * u32::from(pixel[2]) + 150 * u32::from(pixel[1]) + 29 * u32::from(pixel[0])) >> 8)
            as u8
    }));
    let flat = flat_levels(&lumas);
    let mut flat_pixels = vec![0usize; columns * rows];
    for (y, row) in lumas.chunks_exact(width).enumerate().take(rows * CELL_EDGE) {
        let cells = &mut flat_pixels[(y / CELL_EDGE) * columns..][..columns];
        for (x, luma) in row.iter().enumerate().take(columns * CELL_EDGE) {
            cells[x / CELL_EDGE] += usize::from(flat[usize::from(*luma)]);
        }
    }
    let picture = flat_pixels
        .iter()
        .map(|count| count * 100 <= CELL_PIXELS * MAXIMUM_FLAT_CELL_PERCENT)
        .collect::<Vec<_>>();

    let mut visited = vec![false; picture.len()];
    let mut pending = Vec::new();
    let mut candidates = Vec::new();
    for start in 0..picture.len() {
        if !picture[start] || visited[start] {
            continue;
        }
        visited[start] = true;
        pending.push(start);
        let (mut left, mut right) = (start % columns, start % columns);
        let (mut top, mut bottom) = (start / columns, start / columns);
        let mut cells = 0;
        while let Some(index) = pending.pop() {
            let (column, row) = (index % columns, index / columns);
            (left, right) = (left.min(column), right.max(column));
            (top, bottom) = (top.min(row), bottom.max(row));
            cells += 1;
            let neighbors = [
                (column > 0).then(|| index - 1),
                (column + 1 < columns).then(|| index + 1),
                (row > 0).then(|| index - columns),
                (row + 1 < rows).then(|| index + columns),
            ];
            for neighbor in neighbors.into_iter().flatten() {
                if picture[neighbor] && !visited[neighbor] {
                    visited[neighbor] = true;
                    pending.push(neighbor);
                }
            }
        }
        let (across, down) = (right - left + 1, bottom - top + 1);
        let bounds = (
            left * CELL_EDGE,
            top * CELL_EDGE,
            across * CELL_EDGE,
            down * CELL_EDGE,
        );
        if across.min(down) * CELL_EDGE >= MINIMUM_PICTURE_EDGE
            && across.max(down) <= across.min(down) * MAXIMUM_PICTURE_ASPECT_RATIO
            && cells * 100 >= across * down * MINIMUM_PICTURE_FILL_PERCENT
            && has_many_tones(&lumas, width, bounds)
        {
            candidates.push((cells, bounds));
        }
    }
    candidates.sort_by(|first, second| second.0.cmp(&first.0));
    candidates
        .into_iter()
        .take(MAXIMUM_PICTURE_REGIONS)
        .filter_map(|(_, (x, y, width, height))| {
            FrameRegion::new(x as u32, y as u32, width as u32, height as u32).ok()
        })
        .collect()
}

/// Marks the luma levels of the frame's flat tones.
fn flat_levels(lumas: &[u8]) -> [bool; LEVELS] {
    let mut histogram = [0u64; LEVELS];
    for luma in lumas {
        histogram[usize::from(*luma)] += 1;
    }
    let around =
        |level: usize, reach: usize| level.saturating_sub(reach)..=(level + reach).min(LEVELS - 1);
    let mut remaining = histogram;
    let mut flat = [false; LEVELS];
    for _ in 0..MAXIMUM_FLAT_TONES {
        let mut peak = 0;
        for level in 1..LEVELS {
            if remaining[level] > remaining[peak] {
                peak = level;
            }
        }
        let spike = histogram[around(peak, FLAT_TONE_SPIKE)].iter().sum::<u64>();
        if spike * 100 < lumas.len() as u64 * MINIMUM_FLAT_TONE_PERCENT {
            break;
        }
        let surround = histogram[around(peak, FLAT_TONE_SURROUND)]
            .iter()
            .sum::<u64>();
        if spike * 100 >= surround * MINIMUM_FLAT_TONE_SHARPNESS_PERCENT {
            flat[around(peak, FLAT_TONE_REACH)].fill(true);
        }
        remaining[around(peak, FLAT_TONE_REACH)].fill(0);
    }
    flat
}

fn has_many_tones(
    lumas: &[u8],
    frame_width: usize,
    (left, top, width, height): (usize, usize, usize, usize),
) -> bool {
    let mut histogram = [0u64; LEVELS];
    for row in lumas.chunks_exact(frame_width).skip(top).take(height) {
        for luma in &row[left..left + width] {
            histogram[usize::from(*luma)] += 1;
        }
    }
    histogram.windows(TONE_BAND).all(|band| {
        band.iter().sum::<u64>() * 100 <= (width * height) as u64 * MAXIMUM_PICTURE_TONE_PERCENT
    })
}

#[cfg(test)]
pub(crate) mod tests {
    use karma_domain::MonitorId;

    use super::*;
    use crate::{BgraFrame, FrameDimensions, FramePreparationConfig, FramePreparer};

    const WIDTH: usize = 640;
    const HEIGHT: usize = 360;

    /// A screen of one gray shade per pixel.
    pub(crate) fn screen(shade: impl Fn(usize, usize) -> u8) -> PreparedFrame {
        let dimensions = FrameDimensions::new(WIDTH as u32, HEIGHT as u32).unwrap();
        let mut pixels = Vec::with_capacity(WIDTH * HEIGHT * 4);
        for y in 0..HEIGHT {
            for x in 0..WIDTH {
                let value = shade(x, y);
                pixels.extend_from_slice(&[value, value, value, 255]);
            }
        }
        let frame = BgraFrame::new(
            MonitorId("display-1".into()),
            1,
            dimensions,
            dimensions.tight_stride().unwrap(),
            pixels,
        )
        .unwrap();
        FramePreparer::new(FramePreparationConfig::default())
            .prepare(frame)
            .unwrap()
    }

    /// Text lines on a page between a toolbar and a side bar.
    pub(crate) fn document(x: usize, y: usize) -> u8 {
        let noise = (x * 7919 + y * 104_729 + x * y * 31) % 11;
        match (x, y) {
            (_, 0..40) => 60,
            (0..120, _) => 208,
            _ if y % 9 < 5 && noise < 4 => [0, 40, 90, 150][noise],
            _ => 255,
        }
    }

    /// The soft shades of a photo.
    pub(crate) fn photo(x: usize, y: usize) -> u8 {
        (80 + (x * 3 + y * 5) / 8 % 90 + (x * 13 + y * 7) % 23) as u8
    }

    pub(crate) fn photo_in_document(x: usize, y: usize) -> u8 {
        if (200..440).contains(&x) && (80..240).contains(&y) {
            photo(x, y)
        } else {
            document(x, y)
        }
    }

    #[test]
    fn documents_have_no_picture_region() {
        assert!(picture_regions(&screen(document)).is_empty());
        // The same page in dark mode.
        assert!(picture_regions(&screen(|x, y| 255 - document(x, y))).is_empty());
    }

    #[test]
    fn blank_and_single_shade_panels_have_no_picture_region() {
        assert!(picture_regions(&screen(|_, _| 255)).is_empty());
        assert!(picture_regions(&screen(|x, _| (x / 107 * 40) as u8)).is_empty());
    }

    #[test]
    fn photo_in_a_document_is_found() {
        let regions = picture_regions(&screen(photo_in_document));

        assert_eq!(regions, vec![FrameRegion::new(200, 80, 240, 160).unwrap()]);
    }

    #[test]
    fn full_screen_photo_is_one_picture_region() {
        let regions = picture_regions(&screen(photo));

        assert_eq!(regions, vec![FrameRegion::new(0, 0, 640, 360).unwrap()]);
    }

    #[test]
    fn icon_sized_photos_are_ignored() {
        let regions = picture_regions(&screen(|x, y| {
            if (200..240).contains(&x) && (80..120).contains(&y) {
                photo(x, y)
            } else {
                document(x, y)
            }
        }));

        assert!(regions.is_empty());
    }

    #[test]
    fn frames_smaller_than_a_cell_have_no_picture_region() {
        let dimensions = FrameDimensions::new(3, 2).unwrap();
        let frame = BgraFrame::new(
            MonitorId("display-1".into()),
            1,
            dimensions,
            dimensions.tight_stride().unwrap(),
            vec![90; dimensions.tight_byte_len().unwrap()],
        )
        .unwrap();
        let prepared = FramePreparer::default().prepare(frame).unwrap();

        assert!(picture_regions(&prepared).is_empty());
    }
}
