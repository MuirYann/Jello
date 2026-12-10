package net.minecraft.client.gui;

import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;

public class ChatLine<T>
{
    private final int updateCounterCreated;
    private final T lineString;
    private final int chatLineID;
    private final ChatChannel channel;

    public ChatLine(int updatedCounterCreated, T lineString, int chatLineID)
    {
        this(updatedCounterCreated, lineString, chatLineID, ChatChannel.VANILLA);
    }

    public ChatLine(int updatedCounterCreated, T lineString, int chatLineID, ChatChannel channel)
    {
        this.lineString = lineString;
        this.updateCounterCreated = updatedCounterCreated;
        this.chatLineID = chatLineID;
        this.channel = channel == null ? ChatChannel.VANILLA : channel;
    }

    public T getLineString()
    {
        return this.lineString;
    }

    public int getUpdatedCounter()
    {
        return this.updateCounterCreated;
    }

    public int getChatLineID()
    {
        return this.chatLineID;
    }

    public ChatChannel getChannel()
    {
        return this.channel;
    }
}
