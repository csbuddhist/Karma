use std::fmt;

use karma_domain::RiskCategory;
use thiserror::Error;

use crate::{
    FrameDetailSource, ImageInference, PreparedFrame, VIDDEXA_LABELS,
    picture_region::picture_regions,
};

#[derive(Clone, PartialEq)]
pub struct ClassifierOutput {
    labels: Vec<String>,
    probabilities: Vec<f32>,
}

impl fmt::Debug for ClassifierOutput {
    fn fmt(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        formatter
            .debug_struct("ClassifierOutput")
            .field("labels", &self.labels)
            .field("probability_count", &self.probabilities.len())
            .finish()
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum ClassifierOutputError {
    #[error("classifier labels and probabilities have different lengths")]
    LengthMismatch,
    #[error("classifier labels are invalid")]
    InvalidLabels,
    #[error("classifier probability is invalid")]
    InvalidProbability,
    #[error("classifier probability sum is invalid")]
    InvalidProbabilitySum,
}

impl ClassifierOutput {
    pub fn new(
        labels: Vec<String>,
        probabilities: Vec<f32>,
    ) -> Result<Self, ClassifierOutputError> {
        if labels.len() != probabilities.len() {
            return Err(ClassifierOutputError::LengthMismatch);
        }
        if labels.len() != VIDDEXA_LABELS.len()
            || VIDDEXA_LABELS
                .iter()
                .any(|required| labels.iter().filter(|label| label == required).count() != 1)
        {
            return Err(ClassifierOutputError::InvalidLabels);
        }
        if probabilities
            .iter()
            .any(|value| !value.is_finite() || !(0.0..=1.0).contains(value))
        {
            return Err(ClassifierOutputError::InvalidProbability);
        }
        let sum: f32 = probabilities.iter().sum();
        if (sum - 1.0).abs() > 0.01 {
            return Err(ClassifierOutputError::InvalidProbabilitySum);
        }
        Ok(Self {
            labels,
            probabilities,
        })
    }

    pub fn probability(&self, label: &str) -> Result<f32, ClassifierOutputError> {
        self.labels
            .iter()
            .position(|candidate| candidate == label)
            .map(|index| self.probabilities[index])
            .ok_or(ClassifierOutputError::InvalidLabels)
    }
}

pub trait ImageClassifier {
    type Error;

    fn classify(&mut self, frame: &PreparedFrame) -> Result<ImageInference, Self::Error>;

    /// Classifies `frame`, which `detail` can read parts of from its capture.
    fn classify_with_detail(
        &mut self,
        frame: &PreparedFrame,
        _detail: &mut dyn FrameDetailSource,
    ) -> Result<ImageInference, Self::Error> {
        self.classify(frame)
    }
}

/// Hentai at or above this probability counts fully toward the risk score.
const HENTAI_CONFIDENT_PROBABILITY: f32 = 0.95;
/// Weight of a less confident, hentai-dominant probability. Dark, text-heavy
/// screen UI (for example GitHub pages) is commonly misread as line-art hentai.
const HENTAI_UNCONFIRMED_WEIGHT: f32 = 0.5;

/// A picture whose `porn` and `hentai` probabilities add up to this supports a confident hentai
/// result for the frame around it.
const PICTURE_SUPPORT_PROBABILITY: f32 = 0.5;

pub struct ViddexaRiskMapper;

impl ViddexaRiskMapper {
    pub fn map(output: &ClassifierOutput) -> Result<ImageInference, ClassifierOutputError> {
        let porn = output.probability("porn")?;
        let hentai = output.probability("hentai")?;
        let hentai_weight = if hentai >= HENTAI_CONFIDENT_PROBABILITY || porn >= hentai {
            1.0
        } else {
            HENTAI_UNCONFIRMED_WEIGHT
        };
        Self::weighted(output, hentai_weight)
    }

    fn weighted(
        output: &ClassifierOutput,
        hentai_weight: f32,
    ) -> Result<ImageInference, ClassifierOutputError> {
        let explicit =
            output.probability("porn")? + hentai_weight * output.probability("hentai")?;
        let suggestive = output.probability("sexy")?;
        let score = (explicit + 0.35 * suggestive).clamp(0.0, 1.0);
        let mut categories = Vec::with_capacity(2);
        if explicit >= 0.5 {
            categories.push(RiskCategory::Nudity);
        }
        if suggestive >= 0.5 {
            categories.push(RiskCategory::Suggestive);
        }
        Ok(ImageInference {
            score_millis: (score * 1_000.0).round() as u16,
            categories,
        })
    }

    /// Whether the score of `output` rests on a confident hentai probability alone.
    fn rests_on_confident_hentai(output: &ClassifierOutput) -> Result<bool, ClassifierOutputError> {
        let hentai = output.probability("hentai")?;
        Ok(hentai >= HENTAI_CONFIDENT_PROBABILITY && output.probability("porn")? < hentai)
    }
}

/// Scores `frame` with the model behind `run`, and checks a confident hentai result against the
/// pictures in the frame.
///
/// Pages of text, such as documents, code and chats, are sometimes misread as line-art hentai with
/// a probability above [`HENTAI_CONFIDENT_PROBABILITY`], which closed the editor. The result
/// therefore counts fully only when a picture in the frame is explicit on its own. A frame without
/// any, or with harmless ones such as a wallpaper behind the editor, is scored as unconfirmed. Only
/// such results cost the extra inferences.
pub fn infer_confirmed<E: From<ClassifierOutputError>>(
    frame: &PreparedFrame,
    mut run: impl FnMut(&PreparedFrame) -> Result<ClassifierOutput, E>,
) -> Result<ImageInference, E> {
    let output = run(frame)?;
    if !ViddexaRiskMapper::rests_on_confident_hentai(&output)? {
        return Ok(ViddexaRiskMapper::map(&output)?);
    }
    for region in picture_regions(frame) {
        let Ok(picture) = frame.crop(region) else {
            continue;
        };
        let picture = run(&picture)?;
        if picture.probability("porn")? + picture.probability("hentai")?
            >= PICTURE_SUPPORT_PROBABILITY
        {
            return Ok(ViddexaRiskMapper::map(&output)?);
        }
    }
    Ok(ViddexaRiskMapper::weighted(
        &output,
        HENTAI_UNCONFIRMED_WEIGHT,
    )?)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::picture_region::tests::{document, photo_in_document, screen};
    use karma_domain::RiskCategory;

    #[test]
    fn maps_probabilities_by_label_name_not_position() {
        let output = ClassifierOutput::new(
            vec![
                "sexy".into(),
                "drawing".into(),
                "porn".into(),
                "normal".into(),
                "hentai".into(),
            ],
            vec![0.20, 0.05, 0.45, 0.10, 0.20],
        )
        .unwrap();

        let inference = ViddexaRiskMapper::map(&output).unwrap();

        assert_eq!(inference.score_millis, 720);
        assert_eq!(inference.categories, vec![RiskCategory::Nudity]);
    }

    #[test]
    fn suggestive_threshold_adds_category() {
        let output = ClassifierOutput::new(
            vec![
                "normal".into(),
                "hentai".into(),
                "porn".into(),
                "sexy".into(),
                "drawing".into(),
            ],
            vec![0.25, 0.05, 0.05, 0.60, 0.05],
        )
        .unwrap();

        let inference = ViddexaRiskMapper::map(&output).unwrap();

        assert_eq!(inference.score_millis, 310);
        assert_eq!(inference.categories, vec![RiskCategory::Suggestive]);
    }

    fn hentai_output(normal: f32, hentai: f32, porn: f32, drawing: f32) -> ClassifierOutput {
        ClassifierOutput::new(
            vec![
                "normal".into(),
                "hentai".into(),
                "porn".into(),
                "sexy".into(),
                "drawing".into(),
            ],
            vec![normal, hentai, porn, 0.0, drawing],
        )
        .unwrap()
    }

    #[test]
    fn dark_text_page_misread_as_hentai_stays_below_default_threshold() {
        // Probabilities observed for a dark-theme GitHub README screenshot.
        let output = hentai_output(0.061, 0.865, 0.001, 0.073);

        let inference = ViddexaRiskMapper::map(&output).unwrap();

        assert!((433..=434).contains(&inference.score_millis));
        assert!(inference.categories.is_empty());
    }

    #[test]
    fn confident_hentai_counts_fully() {
        let output = hentai_output(0.01, 0.97, 0.01, 0.01);

        let inference = ViddexaRiskMapper::map(&output).unwrap();

        assert_eq!(inference.score_millis, 980);
        assert_eq!(inference.categories, vec![RiskCategory::Nudity]);
    }

    #[test]
    fn hentai_counts_fully_when_porn_is_at_least_as_likely() {
        let output = hentai_output(0.05, 0.45, 0.45, 0.05);

        let inference = ViddexaRiskMapper::map(&output).unwrap();

        assert_eq!(inference.score_millis, 900);
        assert_eq!(inference.categories, vec![RiskCategory::Nudity]);
    }

    /// Scores `frame` with a model that returns `outputs` in turn, and counts its runs.
    fn infer(frame: &PreparedFrame, outputs: Vec<ClassifierOutput>) -> (u16, usize) {
        let mut outputs = outputs.into_iter();
        let mut sizes = Vec::new();
        let inference = infer_confirmed(frame, |input| {
            sizes.push(input.dimensions());
            Ok::<_, ClassifierOutputError>(outputs.next().unwrap())
        })
        .unwrap();
        (inference.score_millis, sizes.len())
    }

    #[test]
    fn document_misread_as_confident_hentai_stays_below_the_threshold() {
        let misread = hentai_output(0.012, 0.971, 0.001, 0.016);

        assert_eq!(infer(&screen(document), vec![misread]), (487, 1));
    }

    #[test]
    fn harmless_picture_beside_text_does_not_confirm_hentai() {
        let misread = hentai_output(0.012, 0.958, 0.0, 0.03);
        let wallpaper = hentai_output(0.80, 0.05, 0.05, 0.10);

        assert_eq!(
            infer(&screen(photo_in_document), vec![misread, wallpaper]),
            (479, 2)
        );
    }

    #[test]
    fn explicit_picture_confirms_hentai() {
        let page = hentai_output(0.01, 0.97, 0.01, 0.01);
        let picture = hentai_output(0.02, 0.60, 0.35, 0.03);

        assert_eq!(
            infer(&screen(photo_in_document), vec![page, picture]),
            (980, 2)
        );
    }

    #[test]
    fn other_results_need_no_confirmation() {
        // Porn, and hentai that is not confident, are scored from the frame alone.
        let porn = hentai_output(0.03, 0.02, 0.95, 0.0);
        assert_eq!(infer(&screen(document), vec![porn]), (970, 1));

        let unconfirmed = hentai_output(0.06, 0.86, 0.0, 0.08);
        assert_eq!(
            infer(&screen(photo_in_document), vec![unconfirmed]),
            (430, 1)
        );
    }

    #[test]
    fn rejects_invalid_probability_vectors() {
        let labels = vec![
            "normal".into(),
            "hentai".into(),
            "porn".into(),
            "sexy".into(),
            "drawing".into(),
        ];
        assert_eq!(
            ClassifierOutput::new(labels.clone(), vec![f32::NAN, 0.2, 0.2, 0.2, 0.2]),
            Err(ClassifierOutputError::InvalidProbability)
        );
        assert_eq!(
            ClassifierOutput::new(labels.clone(), vec![0.4, 0.4, 0.4, 0.0, 0.0]),
            Err(ClassifierOutputError::InvalidProbabilitySum)
        );
        assert_eq!(
            ClassifierOutput::new(labels, vec![0.2, 0.2, 0.2, 0.2]),
            Err(ClassifierOutputError::LengthMismatch)
        );
    }

    #[test]
    fn rejects_duplicate_or_unknown_labels() {
        assert_eq!(
            ClassifierOutput::new(
                vec![
                    "normal".into(),
                    "hentai".into(),
                    "porn".into(),
                    "sexy".into(),
                    "normal".into(),
                ],
                vec![0.2; 5],
            ),
            Err(ClassifierOutputError::InvalidLabels)
        );
    }
}
