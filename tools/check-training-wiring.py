from pathlib import Path
import re

root = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/chessvision/ai'
activity = (root / 'MainActivity.kt').read_text()
home = (root / 'ui/screens/HomeScreen.kt').read_text()
service = (root / 'core/capture/CaptureService.kt').read_text()
training = (root / 'core/guard/TrainingController.kt').read_text()
assert 'CaptureService.trainingIntent(context, requested)' in activity
assert 'onSetTraining(true)' in home and 'onSetTraining(false)' in home
assert '.putExtra(EXTRA_TRAINING_ENABLED, enabled)' in service
assert 'intent.getBooleanExtra(EXTRA_TRAINING_ENABLED, false)' in service
assert 'training.setTraining(requested && projection != null)' in service
assert 'training.shouldAnalyze(isLiveCapture = true)' in service
assert 'container.training.reset()' in service
assert '_training.value = requested' in training
for text in (activity, home, service, training):
    assert not re.search(r'(?i)(?:toggle|flip).{0,7}training|!\s*(?:\w+\.)*isTraining\(', text)
print('PASS explicit switch intent -> service setter and engine gate; no legacy training toggle')
