package app.davplayer.media

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/** 재생 오류를 원인이 드러나는 한국어 문구로 바꿉니다 (서버 응답 코드 포함). */
object PlaybackErrors {
    fun describe(error: PlaybackException): String {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) return httpMessage(cause.responseCode)
            cause = cause.cause
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "네트워크 연결이 끊겼어요."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "파일을 찾을 수 없어요."
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "이 파일을 읽을 권한이 없어요."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "이 기기가 지원하지 않는 코덱이에요."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "지원하지 않는 파일 형식이에요."
            else -> error.errorCodeName
        }
    }

    private fun httpMessage(code: Int): String = when (code) {
        401 -> "인증 실패 (HTTP 401): 이 서버가 파일을 받을 때 아이디·비밀번호를 받아주지 않았어요."
        403 -> "접근 거부 (HTTP 403): 폴더 목록은 볼 수 있지만 파일 읽기 권한이 없는 계정이에요. 서버 관리자에게 이 폴더의 '읽기' 권한을 요청하세요."
        404 -> "파일을 찾을 수 없어요 (HTTP 404). 파일 이름의 특수문자 때문일 수 있어요."
        429 -> "요청이 너무 많다고 서버가 잠시 막았어요 (HTTP 429). 잠시 후 다시 시도하세요."
        416 -> "서버가 이어받기(Range) 요청을 거부했어요 (HTTP 416)."
        in 500..599 -> "서버 내부 오류 (HTTP $code)."
        else -> "서버가 파일 전송을 거부했어요 (HTTP $code)."
    }
}
