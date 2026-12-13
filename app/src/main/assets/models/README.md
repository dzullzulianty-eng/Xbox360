# Offline AI model assets

The active enhancement model is **Real-ESRGAN General x4v3**.

The model file is not committed as a binary asset. During the Gradle build,
`downloadAiModel` fetches the pinned release from:

https://github.com/john-rocky/LiteRT-Models/releases/download/v1/real_esrgan_x4v3.tflite

The build verifies the SHA-256 digest before the model is packaged:

`8a284b295049651c67ffdf35d4f365c1d702c13286836de2a33de76d5324146d`

The packaged Android application uses the model locally through LiteRT CPU.
The installed app does not need network access to enhance photos.
