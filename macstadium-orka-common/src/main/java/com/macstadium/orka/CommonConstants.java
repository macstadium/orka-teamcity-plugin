package com.macstadium.orka;

public class CommonConstants {
    public static final String IMAGE_ID_PARAM_NAME = "cloud.orka.image.id";
    public static final String INSTANCE_ID_PARAM_NAME = "cloud.orka.instance.id";
    public static final String PROFILE_ID_PARAM_NAME = "cloud.orka.profile.id";
    public static final String STARTING_INSTANCE_ID_PARAM_NAME = "cloud.orka.startingInstanceId";
    public static final String METADATA_FILE_PREFIX = "orka_metadata_file";
    public static final String STARTING_INSTANCE_ID_CONFIG_PARAM = "teamcity.agent.startingInstanceId";
    public static final String VM_NAME_METADATA_KEY = "orka_vm_name";
    public static final String IMAGE_ID_METADATA_KEY = "teamcity_image_id";
    public static final String STARTING_INSTANCE_ID_METADATA_KEY = "teamcity_starting_instance_id";
    public static final String PROFILE_ID_METADATA_KEY = "teamcity_profile_id";
    // Not read by the agent plugin: the agent needs serverUrl before any plugin code runs, so it
    // is for whatever starts the agent in the image to read and write into buildAgent.properties.
    public static final String SERVER_URL_METADATA_KEY = "teamcity_server_url";
}
