package com.mdx.ai.data

/** Thin repository over the vision endpoint (photos are sent as base64 data URLs). */
class VisionRepository(private val api: ChatApi) {

    suspend fun recognizePhoto(request: VisionRequest): VisionResponse = api.recognizePhoto(request)
}
