package com.jitlogic.zorka.instrument.libs;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** {@code gen_ai.provider.name} from the class name of a Spring AI model. */
public class SpringAiProviderUnitTest {

    private static void provider(String expected, String className) {
        assertEquals(className, expected, SpringAiModule.providerOf(className));
    }

    @Test
    public void knownProvidersHaveTheirOpenTelemetryName() {
        provider("openai", "org.springframework.ai.openai.OpenAiChatModel");
        provider("openai", "org.springframework.ai.openai.OpenAiEmbeddingModel");
        provider("openai", "org.springframework.ai.openai.OpenAiResponsesChatModel");
        provider("azure.ai.openai", "org.springframework.ai.azure.openai.AzureOpenAiChatModel");
        provider("anthropic", "org.springframework.ai.anthropic.AnthropicChatModel");
        provider("aws.bedrock", "org.springframework.ai.bedrock.converse.BedrockProxyChatModel");
        provider("aws.bedrock", "org.springframework.ai.bedrock.titan.BedrockTitanEmbeddingModel");
        provider("gcp.vertex_ai", "org.springframework.ai.vertexai.gemini.VertexAiGeminiChatModel");
        provider("gcp.gen_ai", "org.springframework.ai.google.genai.GoogleGenAiChatModel");
        provider("mistral_ai", "org.springframework.ai.mistralai.MistralAiChatModel");
        provider("deepseek", "org.springframework.ai.deepseek.DeepSeekChatModel");
    }

    @Test
    public void anyOtherModelIsItsSimpleNameInLowerCase() {
        provider("ollama", "org.springframework.ai.ollama.OllamaChatModel");
        provider("transformers", "org.springframework.ai.transformers.TransformersEmbeddingModel");
        provider("stub", "com.example.Config$StubChatModel");
        provider("mymodel", "MyModel");
    }

    @Test
    public void aGeneratedSubclassCountsAsItsModel() {
        provider("openai", "org.springframework.ai.openai.OpenAiChatModel$$SpringCGLIB$$0");
        provider("ollama", "org.springframework.ai.ollama.OllamaChatModel$$EnhancerBySpringCGLIB$$1a2b");
    }

    @Test
    public void aNameWithNothingLeftIsOther() {
        provider("_OTHER", "com.example.ChatModel");
        provider("_OTHER", "com.example.EmbeddingModel");
        provider("_OTHER", "");
    }
}
