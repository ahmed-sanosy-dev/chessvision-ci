# Release test decisions

- An isolated state test does not prove the button works. Start the test from what the user taps, and drive the actual path through the service and observable effect.
- Check that the regression test fails when the original defect is restored. In a two-tap test, check the first state before the second tap; the broken double toggle also ends at OFF.
- Mark desktop renders as previews, never as Android screenshots. Do not release the training switch or overlay as tested without running the actual UI path.
