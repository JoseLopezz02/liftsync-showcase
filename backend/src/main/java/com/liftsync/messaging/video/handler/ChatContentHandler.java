package com.liftsync.messaging.video.handler;

import com.liftsync.exception.VideoUploadException;
import com.liftsync.messaging.video.ChatContentUpload;
import com.liftsync.messaging.video.ProcessingAttemptClaim;
import com.liftsync.messaging.video.VideoUpload;
import com.liftsync.messaging.video.VideoUploadType;
import com.liftsync.service.chat.ChatContentNotifier;
import com.liftsync.service.chat.ChatService;
import com.liftsync.service.media.VideoTranscodeService;
import org.springframework.stereotype.Service;

@Service
public class ChatContentHandler implements VideoJobHandler {

    private final ChatService chatService;
    private final VideoTranscodeService videoTranscodeService;
    private final ChatContentNotifier chatContentNotifier;

    public ChatContentHandler(ChatService chatService,
                              VideoTranscodeService videoTranscodeService,
                              ChatContentNotifier chatContentNotifier){
        this.chatService = chatService;
        this.videoTranscodeService = videoTranscodeService;
        this.chatContentNotifier = chatContentNotifier;
    }


    @Override
    public VideoUploadType getType() {
        return VideoUploadType.CHAT_CONTENT;
    }

    @Override
    public void validate(VideoUpload job) {
        chatService.validateChatContentUpload(require(job));
    }

    @Override
    public void process(VideoUpload job) throws Exception {
        videoTranscodeService.transcodeChatContent(require(job));
    }

    @Override
    public void markFailed(Long jobId, String failureReason) {
        chatService.markFailed(jobId, failureReason);
    }


    @Override
    public ProcessingAttemptClaim claimAttempts(Long jobId, int maxAttempts) {
       return chatService.claimProcessingAttempt(jobId, maxAttempts);
    }

    @Override
    public void broadcastFailed(Long jobId) {
        chatContentNotifier.broadcastFailed(jobId);
    }

    private ChatContentUpload require(VideoUpload videoJob){
        if(videoJob instanceof ChatContentUpload cc) return cc;
        throw new VideoUploadException("Expected Chat Content Upload, got: " + videoJob.getType());
    }
}
